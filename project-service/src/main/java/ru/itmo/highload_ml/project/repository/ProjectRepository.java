package ru.itmo.highload_ml.project.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.itmo.highload_ml.project.model.Project;

import java.util.UUID;

public interface ProjectRepository extends JpaRepository<Project, UUID> {

    @org.springframework.data.jpa.repository.Query("select p from Project p where exists (select m from ProjectMembership m where m.id.projectId = p.id and m.id.userId = :userId)")
    org.springframework.data.domain.Page<Project> findVisible(UUID userId, org.springframework.data.domain.Pageable pageable);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select p from Project p where p.id = :id")
    java.util.Optional<Project> lockById(UUID id);

    boolean existsByName(String name);
}
