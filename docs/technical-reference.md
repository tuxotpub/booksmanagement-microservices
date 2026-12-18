# Booksmanager – technical reference

The detailed reference for the architecture. New here? Start with the [readme](../readme.md).

Two Spring Boot 4 microservices (JVM 25), each with its own database: author-service in Java, publication-service in Kotlin. The shared `booksmanagement-common` module is Java.

| Module | Port | Database | API |
|---|---|---|---|
| `author-service` | 8081 | `author_db` | `/api/authors`, admin `/api/admin/authors` |
| `publication-service` | 8082 | `publication_db` | `/api/books`, admin `/api/admin/books` |
| `booksmanagement-common` | – | – | shared base entity, CRUD service/controller, error handling, use-case trace logging, correlation-id filter |

## Paged lists

Every endpoint that returns a list returns one page of it, ordered by ISNI (authors) or ISBN (publications):
`GET /api/authors`, `GET /api/books`, `GET /api/books/author/{isni}`.

| Parameter | Default | Allowed |
|---|---|---|
| `page` | 0 (the first page) | 0 – 1000000 |
| `size` | 20 | 1 – 100 |

```
GET /api/authors?page=1&size=2
{"content": [{"isni": "0000000121000032", ...}, {"isni": "0000000121000040", ...}],
 "page": 1, "size": 2, "totalElements": 5, "totalPages": 3}
```

A page beyond the end has an empty `content`; a value out of range is a 400 problem naming the parameter.

## Data model

The services don't share a database, so neither side has a foreign key to the other. Each one keeps its own
one-to-many list of references:

- **author → publications (1:n)**: `bm.author` 1 → n `bm.author_publication(author_id, publication_isbn, status,
  title, description, release_date, type)`
- **publication → authors (1:n)**: `bm.publication` 1 → n `bm.publication_author(publication_id, author_isni, status,
  name, surname, email)`

`author_id` / `publication_id` are the service's own database ids (foreign key to its own aggregate table).
`publication_isbn` / `author_isni` are the other service's public keys. They are not foreign keys, and database ids
never leave a service. The other columns are a local, read-only copy of the other side's details. The copy is
refreshed when the other side confirms the reference or changes those details. Rows stored before the copy existed
have nulls there.

## Reference sync (transactional outbox; Kafka one way, gRPC the other)

The two reference lists are kept in step asynchronously. Each service writes its saga messages to its own
`bm.outbox` table in the same transaction as the change, so a message exists if and only if the change committed.
They are delivered differently in the two directions:

```
publication-service ── tx: publication rows + bm.outbox row ──> publication_db ──WAL──> Debezium ──> topic publication.events ──> author-service
author-service ── tx: author rows + bm.outbox row ──> author_db ──OutboxRelay──gRPC (retry + circuit breaker)──> publication-service:9090
                                                                         <── answer: confirmed / rejected ISBNs ──┘
```

- Creating, updating or deleting a publication whose author references change writes a `PublicationAuthorsChanged`
  row (`{"isbn":"978-…","addedIsnis":[…],"removedIsnis":[]}`) to `bm.outbox`. Debezium's Outbox Event Router streams
  it to `publication.events` (key = ISBN, header `eventType`); author-service adds/removes the publication on those
  authors.
- Creating, updating or deleting an author whose publication references change writes an `AuthorPublicationsChanged`
  row (`{"isni":"…","addedIsbns":[…],"removedIsbns":[…]}`). author-service's `OutboxRelay` (every second) sends it to
  publication-service's gRPC service `AuthorSync` (`publication-grpc-api/src/main/proto/…/author_sync.proto`,
  `ApplyAuthorPublicationsChanged`), applies the answer and deletes the row. Rows are delivered oldest first; the relay
  stops at the first one it can't deliver and starts with it again on the next run, so nothing is lost or reordered
  while publication-service is down.
- Applying a received change never publishes a change event back, so changes don't bounce back and forth.
  Receivers are idempotent (delivery is at-least-once in both directions).

### Saga: pending → confirmed / rejected (choreography + compensation)

Every reference a client adds (on create or update) starts as `PENDING` and is settled by the other service:

```
POST /api/admin/authors {publications:[A, X]}   author I -> [A PENDING, X PENDING]      (tx 1, outbox: AuthorPublicationsChanged)
  relay -> gRPC ApplyAuthorPublicationsChanged: publication-service links I on A; X unknown   (tx 2 there)
        <- answer {confirmed_isbns:[A], rejected_isbns:[X]}
  author-service: A -> CONFIRMED; X removed (compensation), outbox row deleted                (tx 3, publishes nothing)

POST /api/admin/books {authors:[I, Z]}           publication P -> [I PENDING, Z PENDING]  (tx 1, outbox -> Debezium -> Kafka)
  author-service: link P on I; Z unknown                    (tx 2, outbox: PublicationAuthorsConfirmed [I], PublicationAuthorsRejected [Z])
  relay -> gRPC ConfirmPublicationAuthors / RejectPublicationAuthors: I -> CONFIRMED; Z removed (compensation)
```

| Step | author-service → publication-service (gRPC) | publication-service → author-service (Kafka `publication.events`) |
|---|---|---|
| change (create / update / delete) | `ApplyAuthorPublicationsChanged` `{isni, added_isbns, removed_isbns}` | `PublicationAuthorsChanged` |
| reply: added keys that exist (now linked) | `ConfirmPublicationAuthors` `{isbn, isnis}` | answer of `ApplyAuthorPublicationsChanged`: `confirmed_isbns` |
| reply: added keys that don't exist | `RejectPublicationAuthors` `{isbn, isnis}` | answer of `ApplyAuthorPublicationsChanged`: `rejected_isbns` |

- References show their state in the API: `{"isbn":"…","status":"PENDING"}`. `status` is response-only; it is
  accepted but ignored on input, so a GET response can be PUT back unchanged.
- References kept by an update keep their status; only new ones become `PENDING`. Removals take effect immediately
  and need no reply.
- A reference created on the receiving side (because the other side linked it) is `CONFIRMED` right away.
- A rejection only removes a reference that is still `PENDING`. Confirmation, rejection and redelivered messages are
  idempotent, and replies are never answered.
- Status changes are audited by Envers (`status` column in `*_aud`).
- There is no timeout: a reference stays `PENDING` until its reply arrives (Kafka, the outbox and the relay deliver
  it once the other service is up again).

### Resilience of the gRPC calls (author-service → publication-service)

`PublicationGrpcClient` wraps every call in three layers (Resilience4j's own order, outermost first). Retry and
circuit breaker are Resilience4j annotations (`@Retry`, `@CircuitBreaker`) on the client class, applied by the aspects
of `resilience4j-spring-boot4`:

1. **Retry** (Resilience4j, instance `publication-service`): transient failures (`UNAVAILABLE`, `DEADLINE_EXCEEDED`, `ABORTED`,
   `RESOURCE_EXHAUSTED`) are retried 3 times after 200 ms, 400 ms, 800 ms (at most 2 s). Other statuses and an open
   circuit are not retried.
2. **Circuit breaker** (Resilience4j, instance `publication-service`): when at least 50 %
   of the last 10 calls (at least 5) failed on publication-service's side (unavailable, deadline exceeded, internal
   error, …), it opens for 10 s: calls fail at once (`CallNotPermittedException`) instead of each waiting for its
   deadline, and the relay leaves its rows for later. Then 2 trial calls decide between closing and opening again.
   State changes are logged at WARN (`Circuit breaker publication-service: CLOSED_TO_OPEN`).
3. **Deadline** of 2 s per attempt.

All values are properties in author-service's `application.properties` (`resilience4j.retry.instances.publication-service.*`,
`resilience4j.circuitbreaker.instances.publication-service.*`, `booksmanager.grpc.publication.deadline`). The
instance name contains a dash, which a plain environment variable can't express as a map key: override them with
`SPRING_APPLICATION_JSON`, e.g. `{"resilience4j.circuitbreaker.instances.publication-service.wait-duration-in-open-state":"30s"}`.
Whatever the client gives up on, the outbox keeps: the relay tries the row again on its next run. A row that can never be delivered (unparsable, or answered
`INVALID_ARGUMENT`) is logged at ERROR with its payload and dropped, so it doesn't block the others.

The gRPC port (9090) is not published and not routed by Traefik; only author-service reaches it (compose network
`bm-backend`, a NetworkPolicy in Kubernetes). Calls are not authenticated (like the Kafka topics, the network is the
boundary). Inspect it from inside the network, e.g. with `grpcurl` (reflection is on):
`docker run --rm --network bm-backend fullstorydev/grpcurl -plaintext publication-service:9090 list`.

### Dead-letter topic

A received Kafka event whose processing keeps failing is not skipped. It is retried 2 times, 1 s apart
(`booksmanager.messaging.max-retries` / `retry-interval`), and then published to `publication.events.DLT` (written by
author-service, the only consumer). Unparsable payloads go there at once. The consumer then moves on to the next event.

A dead letter keeps key, value and the `eventType` header, plus `kafka_dlt-*` headers (original topic, partition,
offset, consumer group, exception, stack trace). Until it is handled, the reference on the originating side stays
`PENDING`. Inspect:

```bash
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 \
  --topic publication.events.DLT --from-beginning --property print.key=true --property print.headers=true
```

To replay after fixing the cause, publish key, value and `eventType` header back to the original topic; the
consumer is idempotent. Watch the DLT (e.g. alert when it is not empty).

## Run

```bash
./mvnw clean verify                       # build + tests (profile test: in-memory H2)
./mvnw -pl author-service spring-boot:run # profile dev: PostgreSQL etc. from docker-compose.yaml, see below
docker compose up -d --build              # both services (built from source) + one PostgreSQL per service + Kafka + Debezium + Keycloak + Mailpit + UI
```

**Environments** (Spring profiles, `application-<profile>.properties`; `application.properties` holds the shared,
prod-like settings): all three on PostgreSQL. Only the tests use in-memory H2 (profile `test`, test classpath only;
H2 is a test-scope dependency, the images' AOT training run gets a PostgreSQL URL it never connects to).

| | `dev` | `stage` | `prod` |
|---|---|---|---|
| used by | `spring-boot:run` (default), compose, Helm (`services.environment`) | stage cluster | production |
| database connection | env vars, defaults = compose's loopback ports | env vars, required | env vars, required |
| seed data (`data.sql`) | yes | no | no |
| compose support | yes | no | no |
| trace sampling (`TRACING_SAMPLING_PROBABILITY`) | 1.0 | 1.0 | 0.1 |

**A service run locally against the real infrastructure** (IDE or `spring-boot:run`, profile `dev`):
`spring-boot-docker-compose` starts the containers that service needs from `docker-compose.yaml` before the context
starts, and waits until they are healthy: author-service `author-db`, `kafka`, `keycloak`; publication-service
`publication-db`, `connect` (+ Kafka), `keycloak`; both `fluent-bit` (OTLP on localhost:4318) with `lgtm` (Grafana on :3000). It is the same compose project as `docker compose up`, so running
containers are reused, and they keep running when the service stops (`lifecycle-management=start-only`). Stop the
service's own container first (`docker compose stop author-service`), or both would consume the same Kafka group and
relay the same outbox. The compose file is found relative to the working directory (`../docker-compose.yaml`, i.e.
the module directory as with `spring-boot:run`); from another working directory set `BM_COMPOSE_FILE`. The containers
are labelled `org.springframework.boot.ignore` (no service connections: both databases are in one file, the
properties already point to their loopback ports). Stage, prod, tests and the images don't use it (the
dependency is optional and left out of the boot jar). Two things compose doesn't do for a local publication-service:
the author → publication gRPC calls need publication-service on localhost:9090 (run both locally), and Debezium's
connector is registered by `connect-init` only together with the publication-service container; once its Flyway
migration has created `bm.outbox`, register it by hand:

```bash
curl -X PUT -H 'Content-Type: application/json' --data @debezium/publication-outbox-connector.json \
  http://localhost:8083/connectors/publication-outbox-connector/config
```

The web UI exists in three variants, kept side by side for comparison: `frontend-spa/` (one Angular 22 single-page app)
at http://localhost:4200, `frontend-spa-react/` (the same single-page app in React 19 + MUI 9, built with Vite) behind the
same Traefik on its own host name http://react.localhost:4200, and `frontend-mfe/` (Angular 22 micro-frontends: a shell plus an authors and a publications
remote, loaded with Native Federation) at http://localhost:4300. With docker compose the SPA runs behind
**Traefik** (the API gateway: `/api/authors`, `/api/books`, `/api/admin/…`, the SPA on `/`; dashboard at
http://localhost:8080/dashboard/; Swagger UI at http://author-service.localhost:4200/swagger-ui.html and
http://publication-service.localhost:4200/swagger-ui.html; host port configurable with `BM_HTTP_PORT`). The
micro-frontends are hosted outside the gateway, as if from another host: a separate compose project
(`docker compose -f docker-compose.mfe.yaml up -d --build`) with its own Traefik (`BM_MFE_HTTP_PORT`, default 4300;
the shell on `/`, the remotes under `/mfe/<name>/`); the browser calls the APIs cross-origin (`BM_API_URL`), with
CORS answered by the application's Traefik. For
development: `cd frontend-spa && npm install && npm start`, or `cd frontend-mfe && npm install && npm run start:all`
(both on :4200, proxying the APIs to the services on :8081/:8082). See each folder's `README.md`.

## Observability (OpenTelemetry)

Centralised logs, metrics and traces with one agent, **Fluent Bit** (`observability/fluent-bit/`, used by compose and the
Helm chart alike):

```
author-service      ── traces, metrics: OTLP/HTTP :4318 ──▶ fluent-bit ── OTLP ──▶ lgtm: Tempo, Prometheus ─┐
publication-service ── logs: JSON on stdout ▶ log file ──▶ (tail)      ── push ──▶ lgtm: Loki ─────────────┴▶ Grafana
Traefik             ── traces, metrics: OTLP/HTTP ───────────────────────────────▶ lgtm
```

`lgtm` (`grafana/otel-lgtm`) is a development/demo backend with **Grafana** and the three linked data sources
(http://localhost:3000, kind http://grafana.localhost:14200, `admin`/`admin`). In production Fluent Bit's outputs point at
Tempo/Mimir/Loki (or a vendor); the services don't change.

| What | Where |
|---|---|
| dependency | `booksmanagement-common`: `spring-boot-starter-opentelemetry` (traces and metrics; no Logback appender) |
| logs | `logback-spring.xml` (common, console only) with Spring Boot's structured logging, `LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs` in compose and the chart: one JSON object per event with `traceId`, `spanId` and `correlationId`. Fluent Bit tails the container log files (Docker's json-file / `/var/log/containers`), so the last lines of a crashed JVM arrive too, also those that aren't JSON. It resumes after a restart and waits while Loki is down. **A service run locally** (`spring-boot:run`) keeps the readable console, and its logs are not in Loki (its traces and metrics are) |
| Loki | labels `service_name`, `service_namespace`, `job`; structured metadata `level`, `trace_id`, `span_id`, `correlationId` (no label per id: cardinality); the line is the JSON as logged |
| histogram buckets | `HistogramBucketsMeterFilter` (common) gives every timer explicit buckets (5 ms to 10 s). Without them percentiles can't be computed and Fluent Bit's OTLP input answers the whole metrics push with 400. Micrometer's `FunctionTimer`s can't have buckets: don't register any. Symptom: `Failed to publish metrics to OTLP receiver` in the service's log, `non-success cmetrics opentelemetry decode result` in Fluent Bit's |
| Docker access | `fluent-bit` mounts Docker's container directory read-only (`DOCKER_CONTAINERS_DIR`, default `/var/lib/docker/containers`). It holds the logs and configuration (environment variables) of all containers on the host; only lines of containers with the logging tag `bm.<service>` are forwarded |
| configuration | the "Observability" block of both `application.properties`: endpoints `${booksmanager.otlp.endpoint}/v1/{traces,metrics}`, sampling 100 % (`TRACING_SAMPLING_PROBABILITY`), OpenTelemetry semantic conventions (`management.observations.conventions=opentelemetry`: `http.server.request.duration`, `jvm.memory.used`, …), resource `service.namespace=booksmanagement`, `service.instance.id=$HOSTNAME` (Prometheus `job="booksmanagement/<service>"`, `instance`) |
| on / off | `booksmanager.otlp.enabled`: off in the default H2 profile (tests, the image's AOT training run), on in `postgres`. Override with `BOOKSMANAGER_OTLP_ENABLED`; endpoint `OTLP_ENDPOINT` (default `http://localhost:4318`) |
| left out | the actuator's requests (health checks, probes: `ActuatorObservationPredicate`), Spring Security's filter-chain spans, author-service's scheduled relay runs (each gRPC delivery is a trace of its own) |
| gateway | Traefik exports its spans and metrics (`traefik/traefik.yml`, kind: `k8s/kind/traefik-values.yaml`): a trace starts at the gateway and continues in the service (W3C `traceparent`) |
| dashboards | `observability/grafana/dashboards/*.json` (provisioned into the folder "Books management"), plus the image's "JVM Overview (OpenTelemetry)" and "RED Metrics" |

What is traced: incoming HTTP requests, outgoing HTTP calls, author-service's gRPC calls and publication-service's gRPC
server (one trace across both services), author-service's Kafka listener and its dead-letter publishing. Not linked:
the Debezium path (publication-service's outbox row → Kafka → author-service) starts a new trace in the listener,
because the outbox carries no trace context (Debezium's outbox router could propagate a `tracingspancontext`
column), and author-service's relay delivers outbox rows in a trace of its own. No JDBC spans (that would need
`datasource-micrometer`).

The JSON lines of `docker logs` carry `traceId`, a local run's console shows `[correlationId] [traceId-spanId]`: both lead
to the trace in Tempo. Readable `docker logs`: `docker logs author-service | jq -r '"\(.["@timestamp"]) \(.log.level) \(.message)"'`.
In Grafana: a trace → "Logs for this span" (Loki by `trace_id`), a log line → its trace (derived field `trace_id`).
Useful queries: Loki `{service_name="author-service"} | correlationId="<X-Request-Id>"`, TraceQL
`{resource.service.namespace="booksmanagement" && status=error}`, PromQL
`histogram_quantile(0.95, sum by (le, http_route) (rate(http_server_request_duration_seconds_bucket{service_name="author-service"}[5m])))`.

## Sign-in (Keycloak, OpenID Connect)

Everybody can read authors and publications. Changing them needs a login with **Keycloak** (compose:
http://localhost:8180, realm `booksmanagement` imported from `keycloak/realm-booksmanagement.json`; admin console
http://localhost:8180/admin, `admin`/`admin`):

| Who | Authors | Publications |
|---|---|---|
| anybody (signed out, or signed in without a role) | read | read |
| **librarian** (the only realm role, granted by a Keycloak admin) | add, edit, delete | add, edit, delete |

- Authors are data, not users: they have no login. Users are created in Keycloak by its admin (admin console: Users →
  Add user, then Role mapping → `librarian`); there is no self sign-up. Keycloak's emails (password reset) go to
  **Mailpit**: http://localhost:8025.
- The rules are URL-based (`config/SecurityConfig` of each service): only the administration API
  (`/api/admin/authors`, `/api/admin/books`) and its OpenAPI description (`/v3/api-docs/admin`) need the role
  `librarian`; the catalog (`/api/authors`, `/api/books`, `/v3/api-docs/catalog`) and the rest are public.
- Demo login: `librarian@bm.local` / `librarian`.
- The UIs use the authorization code flow with PKCE (public client `bm-ui`, tokens in memory); the services are
  OAuth2 resource servers (JWT: issuer, signature, audience `bm-api`). 401/403 are RFC 9457 problems like every
  other error.
- **Dev secrets only**: the realm file contains the `bm-e2e` client secret and the demo password. For any real
  deployment remove the `bm-e2e` client and the demo user, put
  Keycloak behind HTTPS (`KC_HOSTNAME=https://…`) and adjust the redirect URIs/web origins of `bm-ui`.
- The realm is imported on Keycloak's **first** start only. After changing the realm file, delete the realm in the
  admin console (or the `keycloak-db-data` volume) and restart Keycloak.

### End-to-end tests (Playwright)

`e2e-tests/` (Java, JUnit 5 + Spring Boot test + Playwright for Java) drives the UI in a real browser against a
running stack, including the saga (Kafka + gRPC) confirming a new author ↔ publication link and sign-in through Keycloak's own
login page:

```bash
docker compose up -d --build --wait
./mvnw -Pe2e -pl e2e-tests verify                              # headless Chromium (downloaded on first run)
./mvnw -Pe2e -pl e2e-tests verify -De2e.headless=false -De2e.slow-mo=300   # watch it
./mvnw -Pe2e -pl e2e-tests verify -De2e.base-url=http://staging:4200 -De2e.api-url=http://staging:4200/api   # another stack
```

The module is only in the reactor with `-Pe2e`, so `./mvnw clean verify` doesn't need a browser or the stack. Each
test creates uniquely named data and deletes it afterwards. Traces: `e2e-tests/target/playwright-traces/*.zip`
(`npx playwright show-trace <file>`). On a fresh Linux box the browser may need system libraries:
`./mvnw -Pe2e -pl e2e-tests exec:java -e -Dexec.mainClass=com.microsoft.playwright.CLI -Dexec.args="install-deps chromium" -Dexec.classpathScope=test`.

Keycloak's PostgreSQL (`keycloak-db-data`) and Kafka (`kafka-data`: unconsumed events, Debezium's offsets, consumer offsets)
use named volumes. `author-db` and `publication-db` don't (commented out in `docker-compose.yaml`; `persistent` in the Helm
values): `docker compose down` or a deleted pod discards their data, and they start with the seed data again. Kafka then
still holds Debezium's offsets of the old `publication-db`: reset `kafka-data` too (`docker compose down -v`).

Schema changes are **Flyway** migrations in `<service>/src/main/resources/db/migration` (`V1__init_schema.sql`, then
`V2__…`, `V3__…`), applied once per database on start-up (history: `bm.flyway_schema_history`). Never edit an applied
migration; add a new one (in both services if the change is symmetric). `data.sql` (seed data, local evaluation only) is not a
migration: Boot's SQL init runs it after Flyway on every start and it inserts only into empty tables (off:
`SPRING_SQL_INIT_MODE=never`). `docker compose down -v` resets everything (deletes all data).