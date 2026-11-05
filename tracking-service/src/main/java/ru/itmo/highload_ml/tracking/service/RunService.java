package ru.itmo.highload_ml.tracking.service;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import ru.itmo.highload_ml.tracking.security.Actor;
import org.springframework.security.access.AccessDeniedException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import ru.itmo.highload_ml.tracking.api.dto.*;
import ru.itmo.highload_ml.tracking.exception.*;
import ru.itmo.highload_ml.tracking.mapper.RunMapper;
import ru.itmo.highload_ml.tracking.model.*;
import ru.itmo.highload_ml.tracking.port.ProjectAccess;
import ru.itmo.highload_ml.tracking.repository.RunRepository;

@Service
@RequiredArgsConstructor
public class RunService {
    private final RunRepository runs;
    private final RunMapper mapper;
    private final ProjectAccess projects;
    private final TransactionalOperator transactions;

    public Mono<RunResponse> create(UUID experimentId, CreateRunRequest request, Actor actor) {
        actor.require("ML_ENGINEER");
        return projects.requireExperiment(experimentId, "WRITE", true, actor)
                .then(Mono.defer(() -> runs.save(new Run(experimentId, actor.getId(), request.name()))))
                .map(mapper::toResponse);
    }
    public Mono<RunResponse> getById(UUID id, Actor actor) { return requireRun(id, actor).map(mapper::toResponse); }
    public Mono<Run> requireRun(UUID id, Actor actor) {
        return findRun(id).flatMap(run -> projects.requireExperiment(run.getExperimentId(), "READ", false, actor).thenReturn(run));
    }
    public Mono<Run> requireWrite(UUID id, Actor actor) {
        actor.require("ML_ENGINEER");
        return findRun(id).flatMap(run -> {
            if (!actor.supervisor() && !actor.getId().equals(run.getAuthorId()))
                return Mono.error(new AccessDeniedException("Only the run author may modify it"));
            return projects.requireExperiment(run.getExperimentId(), "WRITE", false, actor).thenReturn(run);
        });
    }
    private Mono<Run> findRun(UUID id) {
        return runs.findById(id).switchIfEmpty(Mono.error(new RunNotFoundException(id)));
    }
    public Flux<RunResponse> findAll(UUID experimentId, Pageable page, Actor actor) {
        return projects.requireExperiment(experimentId, "READ", false, actor).thenMany(Flux.defer(() ->
                runs.findByExperimentId(experimentId, page)
                        .concatWith(Flux.defer(() -> runs.findByExperimentId(experimentId, page.next()).take(1)))))
                .map(mapper::toResponse);
    }

    public Mono<RunResponse> start(UUID id, Actor actor) { return transition(id, RunStatus.RUNNING, actor); }
    public Mono<RunResponse> complete(UUID id, Actor actor) { return transition(id, RunStatus.COMPLETED, actor); }
    public Mono<RunResponse> fail(UUID id, Actor actor) { return transition(id, RunStatus.FAILED, actor); }

    private Mono<RunResponse> transition(UUID id, RunStatus target, Actor actor) {
        return requireWrite(id, actor).then(Mono.defer(() -> transactions.execute(status -> runs.findById(id)
                .switchIfEmpty(Mono.error(new RunNotFoundException(id)))
                .flatMap(run -> {
                    RunStatus expected = target == RunStatus.RUNNING ? RunStatus.CREATED : RunStatus.RUNNING;
                    if (run.getStatus() != expected) return Mono.error(new InvalidRunStateTransitionException(id, run.getStatus(), target));
                    Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
                    if (target == RunStatus.RUNNING) run.setStartedAt(now);
                    else run.setFinishedAt(now.isBefore(run.getStartedAt()) ? run.getStartedAt() : now);
                    run.setStatus(target);
                    return runs.save(run).map(mapper::toResponse);
                })).single()));
    }
}
