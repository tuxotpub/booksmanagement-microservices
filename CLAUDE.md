# CLAUDE.md

Guidance for Claude Code in this repository. This file holds what applies everywhere. Topic details load on
demand (see "Where the details live" at the end): don't copy them back here.

## Build & test

Maven multi-module project (Spring Boot 4, Java 25 target). Use the wrapper from the repo root. A SessionStart hook
(`.claude/hooks/session-jdk.sh`) points `JAVA_HOME` at a JDK 25 if the default `java` is older. If a build still
fails with "release version 25 not supported", set `JAVA_HOME` yourself (e.g. `~/.jdks/zulu25.38.201-ca-jdk25.0.5.1-linux_x64`).

```bash
./mvnw clean verify                                    # all modules + all tests (profile test = H2, no external DB needed)
./mvnw -pl author-service -am test                     # one service (-am also builds booksmanagement-common)
./mvnw -pl author-service -am test -Dtest='AuthorAdminControllerTest#save_mapsDtoToDomainAndBack' -Dsurefire.failIfNoSpecifiedTests=false
./mvnw -pl author-service -am verify -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false -Dit.test=AuthorAdminControllerTestIT   # one *IT (failsafe)
./mvnw -pl author-service spring-boot:run              # profile dev: PostgreSQL/Kafka/Keycloak started from docker-compose.yaml (spring-boot-docker-compose; needs common installed: ./mvnw install -pl booksmanagement-common)
docker compose up -d --build                           # services + one PostgreSQL each + Keycloak + Kafka/Debezium + API gateway (:4200) + UIs: MFE (:4300), SPA (:4400), React SPA (:4500)
./mvnw -Pe2e -pl e2e-tests verify                      # Playwright E2E; builds and starts the compose stack first (spring-boot-docker-compose)
k8s/kind/up.py                                         # same stack on a local kind cluster (Helm), see k8s/README.md
k8s/kubectl/up.py                                      # the same without Helm (kubectl + rendered manifests)
docker compose --profile tools up -d portainer         # optional: Portainer on https://localhost:9443
```

Shortcuts: `/test`, `/verify-changed`, `/e2e`, `/check-parity` (see `.claude/commands/`).

The root pom does **not** inherit from `spring-boot-starter-parent`. It imports `kotlin-bom` and `spring-boot-dependencies`
as BOMs:
- Module poms declare BOM-managed dependencies **without versions**. Only libraries outside the BOMs (springdoc,
  Spring Boot Admin, MapStruct, mockito-kotlin, Playwright, ArchUnit) get a version, in the root `dependencyManagement` via a
  property.
- Upgrading Spring Boot = bump `spring-boot.version`, then align `kotlin.version` (libraries + compiler plugin) and
  the `maven-*-plugin.version` properties with that release's `spring-boot-dependencies` pom.
- What starter-parent provided is in the root `pluginManagement`: `maven.compiler.release`, `-parameters`, the
  `repackage` execution, plugin versions. No `@…@` resource filtering.

JaCoCo checks 80% instruction coverage on `*.application.*` and `*.adapter.inbound.*` classes
(per class, Kotlin's `DefaultImpls` excluded; `haltOnFailure=false`, report only).
Style, also report only (warnings in the build log, the build doesn't fail): Checkstyle with Google Java Style
(`google_checks.xml`, `validate` phase, every Java module, generated sources excluded) and ktlint for
publication-service (`verify` phase, `ktlint_code_style = android_studio` in the root `.editorconfig`, i.e. Google's
Android Kotlin style). `./mvnw -pl publication-service ktlint:format` fixes the Kotlin formatting. Frontends: ESLint
(angular-eslint, `npm run lint`, fails on errors; also run by CI).

**Rule: always check the style of new or changed code** (main and test) before calling a change done. Write it in the
module's style from the start, then run the matching check and fix every finding in the files you touched. A green
build proves nothing here, because Checkstyle and ktlint only report:
- Java: `./mvnw -pl <module> validate` → no Checkstyle `[WARN]` lines.
- Kotlin: `./mvnw -pl publication-service ktlint:format`, then `./mvnw -pl publication-service ktlint:check@ktlint-check`
  → no `[ERROR]` lines (`format` can't break long strings and comments: do that by hand, and tidy awkward breaks).
- Frontends: `npm run lint` in each frontend you changed.

Don't silence a finding (suppression, `@Suppress`, `eslint-disable`, config change) without asking.

**Rule: no avoidable line breaks in Java and Kotlin code** (main and test). Keep a statement, signature, call or
expression on one line as long as it fits the maximum line length, 100 characters including indentation (Checkstyle's
`LineLength`; the same limit in ktlint's `android_studio` style). Break only when the line would be longer, or when
Checkstyle or ktlint requires the break. If you must break, use as few lines as the style allows.

## Repository map

| Path | What | Details |
|---|---|---|
| `booksmanagement-common/` | Java + Lombok: `BaseEntity`, error handling, paging, security, logging, correlation id (auto-configuration) | `booksmanagement-common/CLAUDE.md` |
| `author-service/` | **Java**, port 8081, `/api/authors` + `/api/admin/authors`, DB `author_db`, Kafka (`author.events`/`.replies`) | `author-service/CLAUDE.md` |
| `publication-service/` | **Kotlin**, port 8082, `/api/books` + `/api/admin/books`, DB `publication_db`, Kafka (`publication.events`/`.replies`) | `publication-service/CLAUDE.md` |
| `e2e-tests/` | Java Playwright E2E, only in the `e2e` profile | `.claude/rules/testing.md` |
| `frontend-spa/` | Angular 22 single-page app (not in the Maven build) | `frontend-spa/CLAUDE.md` |
| `frontend-spa-react/` | the same UI as a React 19 + MUI 9 single-page app (Vite), compose: http://localhost:4500 | `frontend-spa-react/CLAUDE.md` |
| `frontend-mfe/` | the same UI as Angular 22 micro-frontends (Native Federation) | `frontend-mfe/CLAUDE.md` |
| `docs/arc42/`, `docs/images/` | arc42 with its diagrams: Structurizr (C4), Diagrams (architecture), PlantUML (UML); `docs/arc42/render.py` draws them and refreshes the generated `docs/images/` | skill `sync-docs` |
| `docker-compose.yaml`, `docker-compose.tls.yaml` (HTTPS), `traefik/`, `keycloak/`, `debezium/`, `observability/`, Dockerfiles, `Jenkinsfile` | Docker stack | `.claude/rules/deployment.md` |
| `k8s/`, `ci/`, CI pipelines, `docker-compose.ci.yaml`, `certs/` | kind + Helm, Argo CD, GitHub/GitLab CI, local GitLab + Nexus, local TLS certificates | `.claude/rules/kubernetes-ci.md` |

## Change symmetry (the most common miss)

- **The two services are structural mirrors** (same packages, class and function names; only Java vs Kotlin idioms
  differ). Purpose: comparing a Java with a Kotlin implementation of the same design, so solve things the same way in both,
  each in its language's idiom. A change in one usually needs the symmetric change in the other. Skill `mirror-change`, agent `service-parity-checker`.
- **A UI change goes into all three frontends.** The REST API is the UI's contract: a DTO change means changing
  `frontend-spa/src/app/features/*/data/`, `frontend-spa-react/src/features/*/data/` and
  `frontend-mfe/projects/*/src/app/features/*/data/` (and possibly the E2E selectors).
- **A compose change usually needs the symmetric change in the Helm chart** (env vars, images, ports, CORS headers,
  realm origins). Agent `deployment-parity-checker`.
- **The pipelines `.github/workflows/ci.yml` and `.gitlab-ci.yml` stay in step** (the docs check is `.github/workflows/docs.yml` and the GitLab job `docs`), and so do the nightly E2E ones
  (`.github/workflows/e2e.yml`, `.gitlab/e2e.yml`, `Jenkinsfile.e2e`); their logic lives in `ci/*.py`.
- Adding a field to an aggregate touches about 10 places: skill `add-field`. A schema change: skill `flyway-migration`.

## Architecture (per service, e.g. `org.tuxotpub.booksmanager.author`)

```
domain/                          Author (aggregate root), PublicationReference (entity in it), Isni/Isbn (value objects), *NotFoundException, *AlreadyExistsException, events
application/port/inbound/        AuthorQueryUseCase (reads), AuthorCommandUseCase (save/update/delete), PublicationSyncUseCase
application/port/outbound/       AuthorRepositoryPort, AuthorEventPublisherPort
application/service/             AuthorService (both use cases, @Transactional boundary), PublicationSyncService
adapter/inbound/web/             AuthorCatalogApi/AuthorAdminApi (HTTP contract), *Controller, AuthorDto/PublicationRefDto, AuthorDtoMapper, AuthorWebExceptionHandler
adapter/inbound/messaging/       Kafka listener of the other side's topics (`*.events` + `*.replies`)
adapter/outbound/persistence/    AuthorEntity/AuthorPublicationEntity, AuthorJpaRepository, AuthorEntityMapper, AuthorPersistenceAdapter
adapter/outbound/messaging/      outbox entities (changes: Debezium; replies: OutboxRelay) + publisher + relay
config/                          OpenApiConfig, SecurityConfig, messaging config
```

- **Dependency rule:** `domain` imports nothing but the JDK and, in Java, Lombok (no Spring/JPA/Jackson or any other library). `application` depends only on
  `domain` and common's `paging`. Spring's `@Service`/`@Transactional` are the one pragmatic exception. Adapters depend on
  `application`/`domain` and never on each other. Wiring is plain component scanning.
- Inbound ports are split into reads and writes (`*QueryUseCase`/`*CommandUseCase`): catalog controllers use queries
  only, admin controllers use commands only.
- Function names are the same across the layers (controller → use case → repository port): `save`,
  `findByIsni`/`findByIsbn`, `findByEmail`, `findAll`, `findByAuthorIsni`, `deleteBy<key>`; `update` goes from controller to use case,
  then the port uses `save`.
- Conversions live in the adapter that owns the outer type (Kotlin extension functions / Java MapStruct mappers).
- Applications are a plain `@SpringBootApplication` (scanning only their own package). Shared beans come from
  common's auto-configuration. Never put `@Component` in common.
- **DDD convention for `domain` types (both services):**
  - **Aggregate roots and entities = `class`** (never a record / `data class`), equal by public key only. Today
    the roots `Author` / `Publication` and, inside them, the references to the other side's aggregate with its details and saga
    status: `PublicationReference` in author-service, `AuthorReference` in publication-service. "Did anything change?" is `hasSameStateAs`, never
    `equals`/`==`.
  - **Value objects = `record` (Java) / `data class` (Kotlin)**, equal by all their values: the public keys `Isni` and
    `Isbn` (not blank). Domain and application (ports too) use them; the adapters convert them from and to `String`, so DTOs,
    entities and Kafka messages keep plain strings. A field gets its own type only if it has a rule or can be mixed up. Domain events and saga replies are immutable values too, so the same form.
- **Aggregates are immutable too: this project's choice, not a DDD rule** (DDD asks it only of value objects). A change returns a
  new instance, so the services can compare the state before and after (saga events, `hasSameStateAs`).
- The application layer never passes the database id.

## Annotation-driven first

**Rule: when an annotation does the job, use it** instead of the programmatic API. Among equivalent annotations, **Spring's
come before any other library's**, and **JPA's (`jakarta.persistence`) before Hibernate's**. Details: `.claude/rules/annotations.md`.

## Externalized configuration first

**Rule: what can differ per environment or may need tuning goes in `application.properties`, not in code.** Use Boot's own
property if there is one, else a `booksmanager.*` property bound by a validated `@ConfigurationProperties` class. Fixed
contracts (topic names, headers, column lengths) stay constants. Details: `.claude/rules/configuration.md`.

## Domain-wide rules

- **Public keys, no technical ids outside the service.** DTOs, URLs, Kafka messages and outbox rows never carry the
  database id. An author is identified by its **ISNI**, a publication by its **ISBN**: plain trimmed strings with no
  format check, `@NaturalId`, unique, required and immutable. A duplicate is an `*AlreadyExistsException` → 409.
  `update` finds the aggregate by the key in the body (unknown → 404).
- **No cross-service foreign keys.** Each service stores the other side's public keys plus a read-only **copy of
  its details** in its own child table (`author_publication`, `publication_author`). Kept in sync asynchronously by a
  saga over Kafka in both directions: each service's changes go through `bm.outbox` + Debezium (`<service>.events`), its
  saga replies through `bm.reply_outbox` + its own `OutboxRelay` (Kafka producer, `<service>.replies`, keyed by the other
  side's key).
  References added by a client are `PENDING` until the other side confirms. Details: `.claude/rules/messaging.md`.
- **The REST API is stable** (paths, JSON shape, `releaseDate` as `dd.MM.yyyy`), defined by the DTOs. Lists are
  paged (`page`/`size`/`sort` → `PageDto`). Unknown JSON fields → 400 (`fail-on-unknown-properties=true`).
  Details: `.claude/rules/web-api.md`.
- **Errors** are RFC 9457 `ProblemDetail`s whose `detail` is always client-safe (never a library exception's
  message). A new client error = a domain exception with a client-written message + a handler in `*WebExceptionHandler`.
  Never throw a plain `IllegalArgumentException`/`IllegalStateException` for client input: it becomes a 500.
- **Security:** Keycloak realm role `librarian` for everything under `/api/admin/**`. Reading is public. URL-based
  rules only, with no ownership logic in the domain.
- **Environments = Spring profiles `dev`, `stage`, `prod`**, all on PostgreSQL (`application-<profile>.properties`;
  `application.properties` = shared, prod-like settings). **Only the tests use H2** (profile `test`, activated by
  `src/test/resources/config/application.properties`; H2 is a test-scope dependency). Compose and the Helm chart
  (`services.environment`) run `dev`.
- **Schema = Flyway** (`ddl-auto=none`). **The product is not productive yet: until it is, every schema change goes
  directly into `V1__init_schema.sql`. Never add another migration file (`V2__…`; a hook blocks it).** Existing databases
  are recreated. Every table change also changes its `bm_aud.<table>_aud`. The SQL must run on both H2 and PostgreSQL.
  Details: `.claude/rules/persistence.md`.

## Logging

- SLF4J, one logger per class: Lombok `@Slf4j` (common, author-service), a `companion object` `LoggerFactory.getLogger(X::class.java)`
  (publication-service). Use parameterized `{}` messages, never concatenation. The exception goes last, without a placeholder.
- INFO for state changes (created/updated/deleted, saga rejection/compensation). DEBUG for flow detail (received/ignored
  Kafka records, delivered outbox rows). 4xx → WARN, message only (`ApiProblems.log`). Unexpected → ERROR with stack trace.
- Log an exception once, where it is handled. Listeners rethrow without logging. The relay logs a failed send at WARN
  (an undeliverable row it drops at ERROR).
- `LogAop` traces public methods of `..application.service..`: DEBUG = arguments + duration, TRACE = results. Off by
  default (`LOGGING_LEVEL_ORG_TUXOTPUB_BOOKSMANAGER=DEBUG`).
- MDC `correlationId`: `CorrelationIdFilter` (`X-Request-Id`, validated, else a UUID, echoed); outside HTTP the annotation
  `@CorrelationId("<SpEL over the parameters>")` (common, applied by `CorrelationIdAop`, only through the Spring proxy):
  the Kafka listeners (`topic-partition@offset`) and `OutboxRowDelivery` (`outbox-<row id>`).
  Shown by `logging.pattern.correlation`. JSON logs: `LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs`.
- Logback setup of both services: common's `logback-spring.xml` (console only: readable pattern or JSON). Levels stay in
  `application.properties`. A `logback-spring.xml` in a service would replace the shared one: don't add one.
- **Observability** (common: `spring-boot-starter-opentelemetry`): traces and metrics over OTLP, logs as ECS JSON on stdout
  (`LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs` in compose/Helm); Fluent Bit (`observability/fluent-bit/`) receives/tails all
  three and forwards them to `lgtm` (grafana/otel-lgtm, Grafana :3000). No Logback OTLP appender. OTLP is on in
  every environment, off in tests and the AOT training run (`booksmanager.otlp.enabled`). Never register a Micrometer `FunctionTimer`: Fluent Bit rejects
  bucketless histograms and with them the whole metrics push (`HistogramBucketsMeterFilter` covers all other timers).
  Console pattern of local runs: `[correlationId] [traceId-spanId]`. Details: `docs/technical-reference.md#observability-opentelemetry`.
- No `spring.jpa.show-sql`: use `logging.level.org.hibernate.SQL=DEBUG` (+ `org.hibernate.orm.jdbc.bind=TRACE`).
  Don't log whole aggregates or DTOs at INFO (they contain emails etc.): log ids only.

## Tests (summary)

Per layer, mirroring the main packages: `domain/*Test` (plain), `application/service/*ServiceTest` (Mockito, ports
mocked), `adapter/inbound/web/*ControllerTest` (standalone MockMvc), `*EntityMapperTest`, messaging tests,
`*ServiceIntegrationTest` (`@SpringBootTest` on seeded H2), `*ControllerTestIT` (failsafe, real HTTP + security
chain), `HexagonalArchitectureTest` (ArchUnit, enforces the dependency rule). Mutating tests use their own keys so
the seed data stays intact. Details, fixtures and pitfalls: `.claude/rules/testing.md`.

## Where the details live

Nested `CLAUDE.md` files load when Claude reads files in their directory. `.claude/rules/*.md` load when a file
matching their `paths:` is read.

| File | Loaded for | Content |
|---|---|---|
| `author-service/CLAUDE.md` | author-service | Java idioms: records, Lombok, MapStruct, Mockito |
| `publication-service/CLAUDE.md` | publication-service | Kotlin idioms: compiler plugins, extension functions, mockito-kotlin |
| `booksmanagement-common/CLAUDE.md` | common | auto-configuration, shared beans |
| `.claude/rules/annotations.md` | all Java and Kotlin files | annotation-first examples, priorities, exceptions, proxy pitfall |
| `.claude/rules/configuration.md` | `application*.properties`, `config` packages | what to externalize, `@ConfigurationProperties`, profiles, secrets |
| `.claude/rules/web-api.md` | web adapters, common, security config | controllers, validation, errors, paging, security, OpenAPI |
| `.claude/rules/persistence.md` | persistence adapters, migrations, `data.sql`, application properties | Flyway, seed data, Envers, projections, merge-on-update |
| `.claude/rules/messaging.md` | domain, application, messaging, debezium | outboxes, Debezium, relay, Kafka, saga, DLT |
| `.claude/rules/testing.md` | `src/test`, `e2e-tests` | per-layer tests, ITs, fixtures, E2E |
| `.claude/rules/deployment.md` | Dockerfiles, compose, traefik, keycloak, Jenkinsfile | images, networks, gateway, Keycloak, Kafka |
| `.claude/rules/kubernetes-ci.md` | `k8s/`, `ci/`, CI pipelines, `docker-compose.ci.yaml`, `certs/` | kind, Helm, Argo CD, GitOps, local GitLab + Nexus, TLS |

Automation in `.claude/`:
- **Skills** (model- and user-invocable): `add-field`, `flyway-migration`, `mirror-change`, `add-list-endpoint`,
  `add-setting`, `add-container`, `sync-docs`.
- **Commands** (user-invoked): `/test`, `/verify-changed`, `/e2e`, `/check-parity`.
- **Subagents** (read-only reviewers): `service-parity-checker`, `conventions-reviewer`, `deployment-parity-checker`.
- **Hooks** (`settings.json`): JDK 25 at session start, block new migration files (pre-production: only V1), symmetry reminders after edits.

**Rule: keep `docs/claude-code-handbook.md` up to date in the same change** when you add, rename, remove or repurpose a
`CLAUDE.md`, rule, skill, command, agent, hook or `.claude/settings.json` entry, or when a change makes one of its examples
wrong (it names real classes, properties and paths). Update the lists above too. No effect on the handbook → leave it alone.

Human-facing docs: `readme.md`, `docs/technical-reference.md`, `docs/arc42/`, `docs/claude-code-handbook.md` (these Claude files explained).
