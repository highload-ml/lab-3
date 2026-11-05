# Highload ML — ЛР3

Реализована область разработчика 1 из командного плана: bootstrap, project-service,
внутренний API, Eureka, Config Server, Gateway и окружение. Tracking реализован на WebFlux + R2DBC (B1–B2), см. [tracking-service/README.md](tracking-service/README.md).
Registry реализован на WebFlux + JPA (B3), см. [registry-service/README.md](registry-service/README.md).
Feign-клиенты, таймауты и Circuit Breaker реализованы (B4). Демонстрация выполняется через
общий Swagger; Python-библиотека в текущий объём работы не входит.

## ЛР3: авторизация — область разработчика 1

Реализованы Spring Security/JWT в project-service и gateway, роли SUPERVISOR/ML_ENGINEER/REVIEWER,
права проектов, bcrypt, административный сброс и offline bootstrap. Полный контракт и перечень
endpoint: [docs/security.md](docs/security.md). Tracking/registry ещё требуют B1–B4 из
[plan_lab3.md](plan_lab3.md): их старые Feign-вызовы не передают JWT и теперь получают 401.

## Запуск

Нужны Docker Compose v2, OpenSSL; для локальной сборки — JDK 21.
Скопируйте `.env.example` в `.env`, задайте четыре пароля БД и `BOOTSTRAP_PASSWORD` (8–72 UTF-8 байта).

```sh
bash scripts/generate-jwt-keys.sh
docker compose --profile tools run --build --rm account-init
docker compose up --build --wait
```

Первая команда отказывается перезаписывать ключи. Вторая создаёт первого супервайзера в пустой
БД и завершается; при повторном запуске данные не меняются. Bootstrap-профиль не включён в
обычные сервисы. Сохраните пароль в менеджере секретов и удалите его из `.env` после инициализации;
для smoke передавайте тестовые credentials через окружение.

Внешний вход — `http://localhost:8080`, Swagger — `/swagger-ui.html`. Порт меняется через
`GATEWAY_PORT`. Config Server, Eureka и базы доступны только внутри Compose. Пароли PostgreSQL
применяются init-скриптом только на пустом томе; изменение `.env` не меняет существующие роли БД.

Для старой базы с паролями-заглушками миграция блокирует вход до сброса. Восстановите выбранный
существующий аккаунт явной одноразовой командой (секреты задаются в `.env`/окружении):

```sh
ACCOUNT_INIT_PROFILE=recover-supervisor docker compose --profile tools run --build --rm account-init
```

`BOOTSTRAP_NICKNAME` здесь — nickname восстанавливаемого аккаунта, `BOOTSTRAP_PASSWORD` — новый
пароль. Команда назначает ему SUPERVISOR; её нельзя запускать как обычный web-сервис.

## Демонстрация в Swagger

1. `POST /api/v1/auth/login`: nickname и password супервайзера. Скопируйте `accessToken` в
   **Authorize → bearerAuth** (без префикса Bearer). Токен действует 15 минут.
2. `POST /api/v1/users`: создайте инженера и ревьюера с полями nickname, password, role.
   Ответы, включая `/api/v1/auth/me`, не содержат пароль или хэш.
3. Выполните login инженера и замените токен в Authorize. Создайте проект через
   `POST /api/v1/projects` с `{"name":"lab3-demo"}`: ownerId определяется токеном.
4. Добавьте ревьюера через `/projects/{projectId}/members` с его userId и ролью EDITOR.
   Инженер может создавать эксперименты; ревьюер читает их, но получает 403 при создании.
5. Инженер получает 403 при создании пользователей или изменении собственной глобальной роли.
   Участник другого проекта получает 403 при чтении этого проекта. Без JWT защищённые URL дают 401.
6. После B1–B4 разработчика 2 продолжите сценарий: инженер создаёт run и регистрирует модель,
   ревьюер выполняет stage/promote. До этого соответствующие цепочки не считаются готовыми.

Смена глобальной роли/пароля не отзывает старый JWT до его истечения; изменение членства проекта
учитывается сразу. Публичной регистрации, refresh token и logout с отзывом токена нет.

## Сборка и тесты

```sh
./gradlew assemble
./gradlew test
./gradlew check jacocoTestReport
# Перед smoke экспортировать BOOTSTRAP_NICKNAME и BOOTSTRAP_PASSWORD тестового супервайзера:
python3 scripts/smoke.py
```

`test` не требует Docker; `check` включает PostgreSQL/Testcontainers и минимум 70% покрытия
бизнес-сервисов. Отчёты: `<module>/build/reports/tests/` и `build/reports/jacoco/test/html/`.
Smoke оставляет тестовые данные с уникальными именами. Старые tracking/registry smoke-скрипты
должен обновить разработчик 2; CI временно запускает только новый общий smoke, сохраняя все Gradle-тесты.

## Запуск JVM отдельно

Запустите PostgreSQL, Config Server и Eureka в доступном локальном окружении. Для project-service
и gateway задайте `JWT_PUBLIC_KEY=file:/absolute/path/jwt-public.pem`, для project-service дополнительно
`JWT_PRIVATE_KEY=file:/absolute/path/jwt-private.pem`. Ключи обязательны; тестового fallback нет.
`JWT_ISSUER` по умолчанию равен highload-ml и должен совпадать у всех сервисов.

```sh
./gradlew :discovery-server:bootRun
./gradlew :config-server:bootRun
DB_PASSWORD=... ./gradlew :project-service:bootRun
./gradlew :api-gateway:bootRun
```

Команды выполняются в отдельных терминалах. Адреса задаются через `CONFIG_SERVER_URL`,
`EUREKA_URL`, `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD`, `SERVER_PORT`.
Config Server при bootRun ищет `../config/`; для JAR из корня задайте `CONFIG_REPO=file:./config/`.

## Разбор бизнес-сервисов

- [Tracking: R2DBC, транзакции и API](tracking-service/README.md).
- [Registry: карта файлов, Reactor + JPA и API](registry-service/README.md).

Оба сервиса получают Config и регистрируются в Eureka. Tracking использует R2DBC
для запросов и JDBC для Liquibase; registry — JPA/JDBC и Liquibase.

## B4: отказы зависимостей

Защита включена в существующих Feign-клиентах через Spring Cloud CircuitBreaker + Resilience4j.
Новых production-классов нет: короткий bean в `TrackingServiceApplication` и
`RegistryServiceApplication` задаёт понятные имена circuit. Остальная обработка находится
в существующих `FeignProjectAccess` (tracking) и `ApiExceptionHandler` (registry).

В каждом приложении свой circuit `project-service`; в registry также есть независимый
`tracking-service`. Все методы одного клиента используют общий circuit своей зависимости.
Настройки находятся в одном месте — `config/application.yml`, выдаваемом Config Server.

| Настройка | Значение | Смысл |
|---|---|---|
| Feign connectTimeout | 2000 мс | Максимальное ожидание установления соединения |
| Feign readTimeout | 5000 мс | Ожидание чтения ответа; это не общий deadline всего HTTP-запроса |
| slidingWindowType / slidingWindowSize | COUNT_BASED / 10 | Статистика последних 10 учитываемых вызовов |
| minimumNumberOfCalls | 5 | До 5 учитываемых вызовов circuit не открывается |
| failureRateThreshold | 50% | Circuit открывается, если доля ошибок достигла 50% |
| waitDurationInOpenState | 10 секунд | После ожидания новый вызов может стать пробным |
| permittedNumberOfCallsInHalfOpenState | 2 | Два пробных вызова для проверки восстановления |
| ignoreExceptions | Feign NotFound, UnprocessableEntity | 404/422 исключены из статистики: это ожидаемые ответы API |

Например, первые 5 неудачных вызовов откроют circuit. В OPEN запросы к зависимости
не отправляются. Через 10 секунд следующий вызов переводит circuit в HALF_OPEN;
два успешных пробных вызова закрывают его. Считаются именно Feign-вызовы, а не внешние
HTTP-запросы: создание run вызывает project-service дважды (эксперимент и членство).

Стандартные настройки Resilience4j, которые не переопределялись: автоматического фонового
перехода OPEN → HALF_OPEN нет, отдельный health indicator не регистрируется,
slow-call порог — 60 секунд и 100% медленных вызовов. При обычных ответах таймаут чтения
Feign срабатывает раньше; медленная потоковая передача не равна общему deadline.

TimeLimiter и дополнительный executor Spring Cloud отключены: Feign уже работает на
`boundedElastic`, а сетевое ожидание ограничено его таймаутами. Bulkhead также отключён.
Так нет второго пула и `ExecutionException`, скрывающего исходный тип ошибки от circuit.
Повторные попытки приложением не добавлены: используется стандартный Feign `Retryer.NEVER_RETRY`.

Недоступность, сетевой таймаут и открытый circuit возвращают безопасный Problem Details
со статусом 503. Ответы 404/422 сохраняют статус. Положительных fallback-ответов нет:
ошибка проверки пользователя или источника прерывает операцию до транзакции БД.
Circuit защищает только удалённый Feign-вызов, поэтому ошибки собственной БД не входят
в статистику зависимости. Роли и JWT project-service/gateway описаны выше; подключение tracking/registry — задачи B1–B4 ЛР3.

Таймауты можно переопределить переменными окружения сервиса `FEIGN_CONNECT_TIMEOUT_MS`,
`FEIGN_READ_TIMEOUT_MS`; circuit — `CB_WINDOW_SIZE`, `CB_MIN_CALLS`, `CB_FAILURE_RATE`,
`CB_OPEN_DURATION`, `CB_HALF_OPEN_CALLS`. Для Docker переменные передаются через environment.

```sh
./gradlew :tracking-service:check :registry-service:check
```

Новые проверки добавлены в существующие `ProjectClientIntegrationTest` и
`RegistryClientIntegrationTest`: реальные Feign-прокси, таймаут, обрыв соединения,
CLOSED → OPEN → HALF_OPEN → CLOSED, независимость зависимостей, игнорирование 404/422
и отсутствие записи в PostgreSQL при отказе. Для детерминированной проверки HALF_OPEN
тесты переводят circuit в это состояние явно, не ожидая 10 секунд.
В тесты копируется тот же production YAML; короткие сетевые таймауты переопределены
только для тестового HTTP-сервера. Запуск Config Server для этих тестов не требуется.
