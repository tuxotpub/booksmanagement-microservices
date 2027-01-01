# Booksmanager – technical reference

The detailed reference for the architecture. New here? Start with the [readme](../readme.md).

Two Spring Boot 4 microservices (JVM 25), each with its own database: author-service in Java, publication-service in Kotlin. The shared `booksmanagement-common` module is Java.

| Module | Port | Database | API |
|---|---|---|---|
| `author-service` | 8081 | `author_db` | `/api/authors`, admin `/api/admin/authors` |
| `publication-service` | 8082 | `publication_db` | `/api/books`, admin `/api/admin/books` |
| `booksmanagement-common` | – | – | shared base entity, error handling, paging, API security, use-case trace logging, correlation-id filter, observability |

## Paged lists

Every endpoint that returns a list returns one page of it, by default ordered by ISNI (authors) or ISBN (publications):
`GET /api/authors`, `GET /api/books`, `GET /api/books/author/{isni}`.

| Parameter | Default | Allowed |
|---|---|---|
| `page` | 0 (the first page) | 0 – 1000000 |
| `size` | 20 | 1 – 100 |
| `sort` | – (by the public key) | one property, optionally with `,asc` or `,desc`: `isni`, `name`, `surname`, `email` (authors); `isbn`, `title`, `releaseDate`, `type` (publications). Ties are ordered by the public key |

```
GET /api/authors?page=1&size=2
{"content": [{"isni": "0000000121000032", ...}, {"isni": "0000000121000040", ...}],
 "page": 1, "size": 2, "totalElements": 5, "totalPages": 3}
```

A page beyond the end has an empty `content`; a value out of range or an unknown `sort` is a 400 problem naming
the parameter.

## Data model

The services don't share a database, so neither side has a foreign key to the other. Each one keeps its own
one-to-many list of references:

![Tables of author_db and publication_db](images/er-data-model.svg)

- **author → publications (1:n)**: `bm.author` 1 → n `bm.author_publication(author_id, publication_isbn, status,
  title, description, release_date, type)`
- **publication → authors (1:n)**: `bm.publication` 1 → n `bm.publication_author(publication_id, author_isni, status,
  name, surname, email)`

`author_id` / `publication_id` are the service's own database ids (foreign key to its own aggregate table).
`publication_isbn` / `author_isni` are the other service's public keys. They are not foreign keys, and database ids
never leave a service. The other columns are a local, read-only copy of the other side's details. The copy is
refreshed when the other side confirms the reference or changes those details. Rows stored before the copy existed
have nulls there.

## Reference sync (transactional outboxes; Kafka in both directions)

The two reference lists are kept in step asynchronously, over Kafka in both directions. Each service writes its saga
messages in the same transaction as the change, so a message exists if and only if the change committed, into one of
two outbox tables:

![Changes over Debezium and saga replies over the OutboxRelay, in both directions](images/arch_messaging.png)

- Creating, updating or deleting an author whose publication references change writes an `AuthorPublicationsChanged`
  row (`{"isni":"…","name":…,"addedIsbns":[…],"removedIsbns":[…],"keptIsbns":[…]}`) to `bm.outbox` and deletes it again
  in the same transaction. Debezium's Outbox Event Router reads the INSERT from the WAL and streams it to
  `author.events` (key = ISNI, header `eventType`); publication-service's `AuthorEventListener` links / unlinks the
  author on those publications. A publication change is the mirror image (`PublicationAuthorsChanged` →
  `publication.events` → author-service's `PublicationEventListener`).
- Each service consumes the two topics with separate listeners and consumer groups (`<service>-events`,
  `<service>-replies`): `PublicationEventListener`/`PublicationReplyListener` in author-service,
  `AuthorEventListener`/`AuthorReplyListener` in publication-service.
- The receiver writes its replies (`*Confirmed`/`*Rejected`) to its `bm.reply_outbox`, keyed by the originator's key
  (publication-service: the author's ISNI; author-service: the publication's ISBN). Its `OutboxRelay` (every second)
  sends the rows oldest first with a Kafka producer (`acks=all`, idempotent) to `<service>.replies`, waits for the
  acknowledgement (10 s) and deletes the row. It stops at the first row it can't deliver and starts with it again on
  the next run, so nothing is lost or reordered while Kafka is down. A row that can never be delivered (too large,
  invalid topic) is logged at ERROR with its payload and dropped.
- Applying a received change never publishes a change event back, so changes don't bounce back and forth.
  Receivers are idempotent (delivery is at-least-once in both directions).

### Saga: pending → confirmed / rejected (choreography + compensation)

Every reference a client adds (on create or update) starts as `PENDING` and is settled by the other service:

![Author I is linked to publication A, which exists, and X, which doesn't](images/seq-saga.svg)

The other direction is the mirror image: `POST /api/admin/books {authors:[I, Z]}` adds I and Z as `PENDING`
(`publication.events`), author-service links the publication on I and doesn't know Z, and its replies (`author.replies`)
confirm I and reject Z.

The life of one reference:

![States of a reference: PENDING, CONFIRMED, REJECTED, removed](images/state-reference-status.svg)

| Step | author change (`AuthorAdminController`) | publication change (`PublicationAdminController`) |
|---|---|---|
| change (create / update / delete), Debezium | `author.events`: `AuthorPublicationsChanged` `{isni, …details, addedIsbns, removedIsbns, keptIsbns}` | `publication.events`: `PublicationAuthorsChanged` `{isbn, …details, addedIsnis, removedIsnis, keptIsnis}` |
| reply: added keys that exist (now linked), relay | `publication.replies`: `AuthorPublicationsConfirmed` `{isni, confirmedIsbns, publications}` | `author.replies`: `PublicationAuthorsConfirmed` `{isbn, confirmedIsnis, authors}` |
| reply: added keys that don't exist, relay | `publication.replies`: `AuthorPublicationsRejected` `{isni, rejectedIsbns}` | `author.replies`: `PublicationAuthorsRejected` `{isbn, rejectedIsnis}` |

- References show their state in the API: `{"isbn":"…","status":"PENDING"}`. `status` is response-only; it is
  accepted but ignored on input, so a GET response can be PUT back unchanged.
- References kept by an update keep their status; only new ones become `PENDING`. Removals take effect immediately
  and need no reply.
- A reference created on the receiving side (because the other side linked it) is `CONFIRMED` right away.
- A rejection only marks a reference that is still `PENDING` as `REJECTED`. It stays visible (API and UIs) until a client
  removes it or the other side links it after all (then `CONFIRMED`). To try again, remove it, save, and add it again: an
  update keeps the status of kept references.
- A rejected reference links nothing: `GET /api/books/author/{isni}` leaves it out, and an author or publication that loses
  its last pending or confirmed reference to a removal on the other side is deleted even if rejected ones remain.
- Confirmation, rejection and redelivered messages are idempotent, and replies are never answered.
- Status changes are audited by Envers (`status` column in `*_aud`).
- There is no timeout: a reference stays `PENDING` until its reply arrives (Kafka, the outboxes and the relays deliver
  it once the other service is up again).

### Reply relay settings

`booksmanager.outbox.relay.*` in both `application.properties`: `enabled` (off in tests), `interval` (1 s between runs),
`send-timeout` (10 s per record). A send that times out may still reach Kafka, so a reply can arrive twice: replies are
idempotent. Every instance of a service runs a relay; each row is
sent and deleted in a transaction that locks it, so the instances take turns and the order is kept. The producer gives up
(`delivery.timeout.ms`, 9 s) before the relay does, so keep it below `send-timeout`.

### Replicas

Both services run with three instances: `deploy.replicas` in compose (`x-service-deploy`), `services.replicas` in the Helm
chart (at least 3, with a PodDisruptionBudget per service). On Kubernetes each service scales out to 6 instances under CPU load
([autoscaling](../k8s/README.md#autoscaling)); compose can't, there only by hand (`--scale author-service=6`). The gateway balances over the healthy ones. The topics have
6 partitions, two per instance with three of them, so a service can scale to six; a seventh instance would serve requests but consume no
messages. Don't change the number on a cluster in use: keys would move to other partitions, which breaks the per-key
order the saga relies on. Flyway serializes
the migrations of instances that start together, and `data.sql` tolerates it (`on conflict do nothing`).

### Kafka cluster

Three KRaft nodes (no ZooKeeper), each broker and controller: `kafka-1` to `kafka-3` in compose, the StatefulSet
`kafka-broker` in the Helm chart (`kafka.replicas`, at least 3). Every topic, including the dead-letter topics, Kafka's
internal ones and Connect's, has 3 replicas, and a write with `acks=all` needs 2 of them (`min.insync.replicas=2`): with
one node down everything keeps working, with two down writes wait (the messages stay in the outboxes). All nodes
of the compose stack share one host, so this covers the loss of a node, not of the machine.

Moving from the former single node: the new nodes start with empty volumes, so let the outboxes and consumers drain
first; records not yet consumed are not carried over. In compose start once with
`docker compose up -d --build --remove-orphans` (the old `kafka` container holds port 29092). The old volume
`kafka-data` stays until you delete it.

### Database connection pool

`spring.datasource.hikari.*` in both `application.properties`, per instance:

| Variable (Helm value) | Default | Meaning |
|---|---|---|
| `DB_POOL_SIZE` (`services.dbPool.size`) | 10 | connections, i.e. concurrent transactions |
| `DB_POOL_TIMEOUT_MS` (`services.dbPool.timeoutMs`) | 3000 | how long a transaction waits for a connection before it fails, in milliseconds (a plain number) |

All instances together (6 × 10, scaled out on Kubernetes 12 × 10) share PostgreSQL's `max_connections` (300, in the chart 450) with Keycloak, Debezium and, while the
[read replica](#read-replica) is down, its readers. Raise the pool only if
`hikaricp_connections_pending` (Grafana) stays above 0 while PostgreSQL has CPU to spare. A Kafka record whose transaction
gets no connection counts as failed: with the defaults it goes to the dead-letter topic after about 11 s
(3 attempts of 3 s, 1 s apart), so a longer database outage needs a replay, or a higher `booksmanager.messaging.max-retries`.

### Request limits at the gateway

Traefik lets at most `API_MAX_IN_FLIGHT` (Helm: `gateway.maxInFlightRequests`), default 300, requests at once through to a service's API
(middleware `api-limit`). The rest gets a `429` at once, as plain text rather than a problem detail, instead of queuing for a database
connection; the UIs show their general error message. This limit is for all clients together. On Kubernetes the catalog and the
administration paths are counted separately, and each gateway pod counts for itself. The API paths of the `*-service.localhost`
hosts are limited too, their other paths (Swagger UI, actuator) aren't.

300 is a generous starting value, not a measured one. Lower it if requests still fail waiting for a connection
(`hikaricp_connections_pending`) under load; raise it if `429`s appear while the services and PostgreSQL have capacity to spare.

Before that, the middleware `api-rate-limit` limits each client IP, so that one client can't use up the limit above for all:

| Variable (Helm value) | Default | Meaning |
|---|---|---|
| `API_RATE_LIMIT` (`gateway.rateLimit.average`) | 100 | requests per second of one client IP, counted per service as above; 0 = no limit |
| `API_RATE_BURST` (`gateway.rateLimit.burst`) | 200 | how many may come at once after a quiet moment |

The IP is that of the connection to Traefik; `X-Forwarded-For` doesn't count, since any client can set it. Clients that arrive with the same
IP share one limit:

- an office or mobile network behind NAT (hence the generous default);
- requests from the Docker host itself, and everything on kind: the node port replaces the client's IP with the node's;
- all clients behind another proxy or load balancer. Then Traefik has to trust that proxy (`forwardedHeaders.trustedIPs` of the entry point)
  and the middleware needs `sourceCriterion.ipStrategy.depth`.

A load test from one machine measures this limit instead of the services: switch it off with `API_RATE_LIMIT=0`.

### Read replica

Optional and off by default: a second PostgreSQL server, `postgres-replica`, that follows `postgres` by streaming replication (all databases) and answers part
of the reads. Why it is built this way: [ADR-16](arc42/chapters/09_architecture_decisions.adoc).

```bash
DB_REPLICA_ENABLED=true docker compose --profile replica up -d              # compose: needs both the switch and the profile
HELM_ARGS="--set postgres.replica.enabled=true" k8s/kind/up.py              # kind
docker compose exec postgres psql -U postgres -c "select application_name, state, replay_lag from pg_stat_replication"
```

| Read or write | Database |
|---|---|
| lists, and authors by email, without signing in | replica |
| the same for signed-in users | primary: they would miss their own change, because the replica lags behind a little |
| single reads (`GET /api/authors/{isni}`, `GET /api/books/{isbn}`) | primary: the answer is [cached](#redis-cache) |
| writes, the saga, the reply relay, Flyway, seed data | primary |

The code chooses with `@Transactional(readOnly = true)`: `ReadReplicaAutoConfiguration` (common) sends such a transaction through
`ReadOnlyRoutingDataSource`, every other one to the primary.

| Variable (Helm value) | Default | Meaning |
|---|---|---|
| `DB_REPLICA_ENABLED` (`postgres.replica.enabled`) | `false` | use the replica |
| `DATASOURCE_REPLICA_URL` (set by the chart) | none, except in `dev` | JDBC URL: the replica, then the primary as fallback, with `targetServerType=preferSecondary` |
| `DB_REPLICA_POOL_SIZE` (`postgres.replica.poolSize`) | 10 | connections per instance, on top of `DB_POOL_SIZE` |

`booksmanager.datasource.replica.max-lifetime` (5 min) is how long a connection is kept. Login and the other pool settings are those of the primary.

- **Replica down:** requests using a connection to it at that moment can fail (500); the following ones read from the primary. Once it is back,
  the reads return to it within about `max-lifetime`.
- **Replica down for too long:** the primary keeps 512 MB of WAL for it (`wal_keep_size`; Helm: `postgres.replication.walKeepSize`). If its log says
  `requested WAL segment ... has already been removed`, delete its volume (kind: volume claim and pod), and it copies the primary again.
- **It is no standby:** nothing promotes it if the primary fails.
- **An existing `postgres-data` volume** lacks the replica's login, which is created with an empty volume only. Add it by hand once (or start over with
  `docker compose down -v`, which deletes all data):

```bash
docker compose exec postgres psql -U postgres -c "create role replicator replication login password 'replicator'"
docker compose exec postgres sh -c 'echo "host replication replicator all scram-sha-256" >> "$PGDATA/pg_hba.conf"'
docker compose exec postgres psql -U postgres -c "select pg_reload_conf()"
```

### Redis cache

**Added for evaluation**: the cache is there to find out whether it is worth its complexity, not because the database is known
to be too slow. It is on by default (`spring.cache.type=redis`) and can be switched off with `CACHE_TYPE=none`; nothing depends on it.
An environment without Redis should switch it off, the others set `REDIS_HOST`. Why it is built this way:
[ADR-15](arc42/chapters/09_architecture_decisions.adoc).

A cache keeps the answer to a read in memory. The first read of an author (a *miss*) loads it from the database and stores it in
Redis; the next ones (*hits*) get it from there, until it changes or expires. Spring Cache annotations do this for the catalog's single reads
(`GET /api/authors/{isni}`, `GET /api/books/{isbn}`) in Redis, as JSON, shared by all instances. Lists and the lookup by email
always read the database (or its [replica](#read-replica)).

```bash
CACHE_TYPE=none docker compose up -d                           # compose: cache off (the redis container stays, idle)
HELM_ARGS="--set redis.enabled=false" k8s/kind/up.py           # kind: cache off, no Redis
docker compose exec redis redis-cli --scan                     # the entries, e.g. author-service:authors::<isni>
```

- `@Cacheable` is on the catalog controllers, so a hit needs no database connection. A changed aggregate (librarian or
  saga) is evicted after the commit (`AuthorCacheEviction`, `PublicationCacheEviction`).
- `CACHE_TTL` (60 s; Helm: `redis.timeToLive`) limits how long an entry can be stale: if a read that started before a change
  stores the old state after the eviction, or if the eviction fails because Redis is down.
- Redis is not required: a failed access is logged (WARN) and the database answers. The timeouts are 500 ms, so an outage can slow
  these reads down. It isn't part of the health check.
- Hits and misses are the metric `cache.gets` (tag `result`).

**How to evaluate it:** run the same load on the single reads twice, with `CACHE_TYPE=none` and with `CACHE_TYPE=redis`, on realistic data
(the demo data is too small), and compare in Grafana:

| Compare | Speaks for the cache |
|---|---|
| response times (p95) of the single reads | clearly lower with the cache |
| `hikaricp_connections_active` / `_pending`, PostgreSQL's CPU | the database is the bottleneck without it |
| share of hits in `cache.gets` | high: the same entries are read again within `CACHE_TTL` |

If the database copes without it, switch the cache off by default or remove it: it costs a container, and entries can be stale for up to `CACHE_TTL`.

### Dead-letter topic

A received Kafka record whose processing keeps failing is not skipped. It is retried 2 times, 1 s apart
(`booksmanager.messaging.max-retries` / `retry-interval`), and then published to `<topic>.DLT` by the consumer
(author-service: `publication.events.DLT`, `publication.replies.DLT`; publication-service: `author.events.DLT`,
`author.replies.DLT`). Unparsable payloads go there at once. The consumer then moves on to the next event.

![Retries, then the dead-letter topic](images/seq-dead-letter.svg)

A dead letter keeps key, value and the `eventType` header, plus `kafka_dlt-*` headers (original topic, partition,
offset, consumer group, exception, stack trace). Until it is handled, the reference on the originating side stays
`PENDING`. Inspect:

```bash
docker compose exec kafka-1 /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka-1:9092 \
  --topic publication.events.DLT --from-beginning --property print.key=true --property print.headers=true
```

To replay after fixing the cause, publish key, value and `eventType` header back to the original topic; the
consumer is idempotent. Watch the DLT (e.g. alert when it is not empty).

## Run

```bash
./mvnw clean verify                       # build + tests (profile test: in-memory H2)
./mvnw -pl author-service spring-boot:run # profile dev: PostgreSQL etc. from docker-compose.yaml, see below
docker compose up -d --build              # both services (built from source) + one PostgreSQL with a database per service + Kafka + Debezium + Keycloak + Mailpit + UI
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

**Threads and shutdown** (both services, `application.properties`): HTTP requests, the Kafka listeners and the scheduled
relay run on virtual threads (`spring.threads.virtual.enabled=true`); the [connection pool](#database-connection-pool)
limits concurrent database work. On SIGTERM a service refuses new requests and gives running ones up to 20 s per
shutdown phase (`SHUTDOWN_TIMEOUT`). The runtime waits longer before it kills the JVM: `stop_grace_period: 30s` in
compose, `terminationGracePeriodSeconds: 45` (after a 5 s `preStop` sleep) in the Helm chart.

**A service run locally against the real infrastructure** (IDE or `spring-boot:run`, profile `dev`):
`spring-boot-docker-compose` starts all containers of `docker-compose.yaml` except `author-service`, `publication-service`,
`connect-init` (it depends on both), `traefik`, the UIs and `portainer` before the context starts, and waits until they are healthy. The list is
`spring.docker.compose.start.arguments`: add a new compose service there. The gateway (:4200) routes `/api` only to
containers, so to use a UI with a locally run service, start its dev server (see below; it uses the same port, so if
`traefik` still runs from `docker compose up`, stop it first). It is the same compose project as `docker compose up`, so running
containers are reused, and they keep running when the service stops (`lifecycle-management=start-only`). Stop the
service's own containers first (`docker compose stop author-service`), or both would consume the same Kafka group and
relay the same outbox. `spring-boot:run` passes the compose file's absolute path as
`BM_COMPOSE_FILE` (root pom; override with `-Dbm.compose.file=...`). An IDE run doesn't read the pom: without `BM_COMPOSE_FILE`
the file is found relative to the working directory (`docker-compose.yaml`, i.e. from the repository root, IntelliJ's default). The containers
are labelled `org.springframework.boot.ignore` (no service connections: both databases are on one server, the
properties already point to its loopback port). Stage, prod, tests and the images don't use it (the
dependency is optional and left out of the boot jar). What compose doesn't do for a locally run service:
it doesn't register Debezium's connectors. Once both services have started (their Flyway migrations create `bm.outbox`), run:

```bash
docker compose up --no-deps connect-init
```

The web UI exists in three variants, kept side by side for comparison: `frontend-mfe/` (Angular 22 micro-frontends: a shell
plus an authors and a publications remote, loaded with Native Federation) at http://localhost:4300, `frontend-spa/` (one
Angular 22 single-page app) at http://localhost:4400 and `frontend-spa-react/` (the same single-page app in React 19 +
MUI 9, built with Vite) at http://localhost:4500 (`BM_MFE_HTTP_PORT`, `BM_SPA_HTTP_PORT`, `BM_REACT_HTTP_PORT`). All three are
hosted outside the API gateway, as if from another host: each is served by its own nginx (which adds the security headers
and gzip), the shell's also proxies `/mfe/<name>/` to the remotes. **Traefik** is the gateway of the APIs only
(`/api/authors`, `/api/books`, `/api/admin/…` on http://localhost:4200, `BM_HTTP_PORT`; dashboard at
http://localhost:8080/dashboard/; Swagger UI at http://author-service.localhost:4200/swagger-ui.html and
http://publication-service.localhost:4200/swagger-ui.html). The browser calls it cross-origin (`BM_API_URL`), and it answers
CORS for the three UI origins. For
development: `cd frontend-spa && npm install && npm start` (`frontend-spa-react`: the same), or
`cd frontend-mfe && npm install && npm run start:all`
(all on :4200, proxying the APIs to the services on :8081/:8082; `npm run start:gateway` proxies to the gateway of a
compose stack started with `BM_HTTP_PORT=4280` instead). See each folder's `README.md`.

**Upgrading from the separate compose files** (`docker-compose.mfe.yaml`, `docker-compose.tools.yaml`; UIs behind Traefik):

- Remove the containers of the old projects first, their names and ports are reused:
  `docker compose -p bm-mfe down` and `docker compose -p bm-tools down`. Portainer starts with a new, empty volume (the
  old one, `bm-tools_portainer-data`, stays until you delete it).
- Keycloak imports the realm on its first start only: an existing one doesn't know the origins http://localhost:4400 and
  http://localhost:4500, so signing in there fails. Add them to the client `bm-ui` in the admin console (redirect URIs and
  post-logout redirect URIs with `/*`, web origins without), or delete the realm and restart Keycloak.
- kind: the new host ports need a new cluster (`k8s/kind/down.py`, then `up.py`; deletes its data).

## TLS

By default everything runs on plain HTTP on the loopback (browsers treat `localhost` as secure). HTTPS exists
for three local setups, with certificates of a local CA that `certs/create.py` creates in `certs/generated/` (not in git):

| Setup | Where TLS ends | Still plain HTTP |
|---|---|---|
| compose (`docker-compose.tls.yaml`): optional | Traefik (APIs, `*-service.localhost`), the UIs' nginx, Keycloak | traffic between the containers, Mailpit, Grafana, Traefik dashboard, optional tools |
| GitLab + Nexus (`ci/local/setup.py`): always | the Traefik container `proxy` in `docker-compose.ci.yaml` | proxy → GitLab, Nexus |
| kind (`TLS=1 k8s/kind/up.py`): optional | Traefik (APIs, `*.localhost` hosts), the UIs' nginx, Keycloak; see [k8s/README.md](../k8s/README.md#https) | traffic inside the cluster, Mailpit, Traefik dashboard, Headlamp |

For the traffic inside the cluster (Kafka, PostgreSQL, OTLP, …) there is a second option with its own certificates, Istio's mutual
TLS (`MESH=1`): [k8s/README.md](../k8s/README.md#mutual-tls-inside-the-cluster-istio-ambient).

For compose, same ports with `https://`; pass both files to every command, a plain `docker compose up -d` goes back to HTTP:

```bash
certs/create.py
docker compose -f docker-compose.yaml -f docker-compose.tls.yaml up -d --build
```

Keycloak keeps the origins of its first start, so signing in fails on an existing realm: delete the realm `booksmanagement`
in the admin console and restart Keycloak (users added since are lost). The same applies when going back to HTTP. The E2E tests
and `spring-boot:run` use HTTP.

`setup.py` and `up.py` call `certs/create.py` themselves. It keeps the CA (10 years) and renews the certificate (397 days) from 30 days
before it expires: run the setup script again then (compose: `certs/create.py`, then restart `traefik`, `keycloak` and the UIs). The CA can only sign for `localhost`, `gitlab`, `nexus` and `127.0.0.1`,
but keep `ca.key` private anyway.

Trust `certs/generated/ca.crt` once, else browsers warn (and block the UIs' calls to the APIs and Keycloak):

- curl, git and other system tools (Debian/Ubuntu): `sudo cp certs/generated/ca.crt
  /usr/local/share/ca-certificates/bm-local-ca.crt && sudo update-ca-certificates`
- Chrome/Chromium (package `libnss3-tools`): `certutil -d sql:$HOME/.pki/nssdb -A -t C,, -n bm-local-ca -i certs/generated/ca.crt`
- Firefox: Settings → Privacy & Security → Certificates → View Certificates → Authorities → Import

## Observability (OpenTelemetry)

Centralised logs, metrics and traces with one agent, **Fluent Bit** (`observability/fluent-bit/`, used by compose and the
Helm chart alike):

![Telemetry from the services and Traefik over Fluent Bit to Grafana](images/arch_observability.png)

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
| configuration | the "Observability" block of both `application.properties`: endpoints `${booksmanager.otlp.endpoint}/v1/{traces,metrics}`, sampling 100 %, `prod` 10 % (`TRACING_SAMPLING_PROBABILITY`), OpenTelemetry semantic conventions (`management.observations.conventions=opentelemetry`: `http.server.request.duration`, `jvm.memory.used`, …), resource `service.namespace=booksmanagement`, `service.instance.id=$HOSTNAME` (Prometheus `job="booksmanagement/<service>"`, `instance`) |
| on / off | `booksmanager.otlp.enabled`: on in every environment (`dev`, `stage`, `prod`), off in the tests and the image's AOT training run. Override with `BOOKSMANAGER_OTLP_ENABLED`; endpoint `OTLP_ENDPOINT` (default `http://localhost:4318`) |
| left out | the actuator's requests (health checks, probes: `ActuatorObservationPredicate`), Spring Security's filter-chain spans, the outbox relays' scheduled runs (each reply sent is a trace of its own) |
| gateway | Traefik exports its spans and metrics (`traefik/traefik.yml`, kind: `k8s/kind/traefik-values.yaml`): a trace starts at the gateway and continues in the service (W3C `traceparent`) |
| Kubernetes itself | only in the chart: metrics of nodes, pods and workloads, events and the other containers' logs, see [k8s/README.md](../k8s/README.md#monitoring-kubernetes-itself) |
| dashboards | `observability/grafana/dashboards/*.json` (provisioned into the folder "Books management"), plus the image's "JVM Overview (OpenTelemetry)" and "RED Metrics" |

What is traced: incoming HTTP requests, outgoing HTTP calls, both Kafka listeners, the relays' sends (the reply's
`traceparent` header links the send to the consumer's span) and the dead-letter publishing. Not linked: the Debezium
path (a change's outbox row → Kafka → the other service) starts a new trace in the listener, because the outbox carries
no trace context (Debezium's outbox router could propagate a `tracingspancontext` column). No JDBC spans (that would need
`datasource-micrometer`).

The JSON lines of `docker logs` carry `traceId`, a local run's console shows `[correlationId] [traceId-spanId]`: both lead
to the trace in Tempo. Readable `docker logs`: `docker compose logs --no-log-prefix author-service | jq -r '"\(.["@timestamp"]) \(.log.level) \(.message)"'`.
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

![Sign-in with PKCE, then a request with the token](images/seq-sign-in.svg)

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
  admin console and restart Keycloak.

### End-to-end tests (Playwright)

`e2e-tests/` (Java, JUnit 5 + Spring Boot test + Playwright for Java) drives the UI in a real browser against a
running stack, including the saga (Kafka, Debezium and the reply relays) confirming a new author ↔ publication link and sign-in through Keycloak's own
login page:

```bash
./mvnw -Pe2e -pl e2e-tests verify                              # headless Chromium (downloaded on first run)
./mvnw -Pe2e -pl e2e-tests verify -De2e.headless=false -De2e.slow-mo=300   # watch it
./mvnw -Pe2e -pl e2e-tests verify -Dspring.profiles.active=kind            # the running kind cluster
E2E_STAGING_HOST=staging-server ./mvnw -Pe2e -pl e2e-tests verify -Dspring.profiles.active=staging   # the staging server
```

The Spring profile picks the target (`application-<profile>.properties` in the module; `SPRING_PROFILES_ACTIVE` works too).
`kind` and `staging` start nothing: the target must be running. Any other stack: set `e2e.base-url`, `e2e.api-url` and
`e2e.auth-url`, and `spring.docker.compose.enabled=false`. If staging has its own secret or login, pass `E2E_CLIENTSECRET` and
`E2E_LIBRARIAN` (`email:password`) as environment variables.

Without a profile, Spring Boot's Docker Compose support (`spring.docker.compose.*` in the module's `application.properties`) builds and starts
the stack with the Angular SPA before the tests and leaves it running. `docker-compose.e2e.yaml` lets it wait until
`connect-init` has registered the connectors. For another UI pass the whole service list, e.g. the micro-frontends:
`-De2e.base-url=http://localhost:4300 -Dspring.docker.compose.start.arguments=--build,traefik,keycloak,author-service,publication-service,connect-init,frontend-spa,shell,authors-mfe,publications-mfe`.

The module is only in the reactor with `-Pe2e`, so `./mvnw clean verify` doesn't need a browser or the stack. Each
test creates uniquely named data and deletes it afterwards. They also run nightly on their own pipelines, `.github/workflows/e2e.yml`,
`.gitlab/e2e.yml` and `Jenkinsfile.e2e` (GitHub's is manual only for now, GitLab needs a pipeline schedule, Jenkins a job: see the files), which keep the traces and the container logs as
artifacts. Traces: `e2e-tests/target/playwright-traces/*.zip`
(`npx playwright show-trace <file>`). On a fresh Linux box the browser may need system libraries:
`./mvnw -Pe2e -pl e2e-tests exec:java -e -Dexec.mainClass=com.microsoft.playwright.CLI -Dexec.args="install-deps chromium" -Dexec.classpathScope=test`.

### Load tests (Gatling)

`load-tests/` (Java, Gatling) puts load on the APIs of a stack that is already running. `CatalogReadSimulation`: anonymous visitors list the
authors, open one, list the publications, open one (4 requests, about 3 s). The number of new visitors per second rises level by level.

```bash
API_RATE_LIMIT=0 docker compose up -d            # all load comes from one IP: switch the gateway's limit per IP off
./mvnw -Pload -pl load-tests gatling:test        # 10 to 50 new visitors per second (40 to 200 requests), 2.5 minutes
HELM_ARGS="--set gateway.rateLimit.average=0" k8s/kind/up.py                                    # the same on kind
./mvnw -Pload -pl load-tests gatling:test -Dload.api-url=http://localhost:14200/api
```

| Property (`-D…`) | Default | Meaning |
|---|---|---|
| `load.api-url` | `http://localhost:4200/api` | the APIs at the gateway |
| `load.users-per-second` | 10 | new visitors per second on the first level, and how many more on each further one |
| `load.levels`, `load.level-seconds` | 5, 30 | number and length of the levels |
| `load.max-p95-ms` | 500 | the run fails if the 95th percentile of the response times is higher |
| `load.max-failed-percent` | 1 | the run fails if this share of the requests, or more, fails |

Report: `load-tests/target/gatling/<run>/index.html`. During the run Grafana shows the services' side (CPU, `hikaricp_connections_pending`, response
times). Many `429`s in the report: the limit per IP is still on, or `API_MAX_IN_FLIGHT` is reached.

Read the results with care: the load generator and the whole stack share one machine, so they compare settings but don't tell what
production can take. The demo data is only a few rows, and single reads come from the Redis cache (`CACHE_TYPE=none` measures the database).

Compose runs one PostgreSQL server, `postgres` (localhost:5432), with one database per service: `author_db` and
`publication_db` (each with its own schemas `bm` and `bm_aud`) and `keycloak`. The Helm chart does the same (`postgres.databases`).
PostgreSQL (`postgres-data`, all three databases) and Kafka (`kafka-1-data` to `kafka-3-data`: unconsumed events, Debezium's
offsets, consumer offsets) use named volumes, so `docker compose down` keeps the data. Delete them only together
(`docker compose down -v`): Debezium's offsets in Kafka belong to these databases (in the chart: `k8s/kind/down.py`).

The schema is a **Flyway** migration, `<service>/src/main/resources/db/migration/V1__init_schema.sql`, applied once per
database on start-up (history: `bm.flyway_schema_history`). Until the product is productive, every schema change edits
this file (in both services if the change is symmetric) and no further migration is added; databases that ran the old
version fail validation and must be recreated (`docker compose down -v`). `data.sql` (seed data, local evaluation only) is not a
migration: Boot's SQL init runs it after Flyway on every start and it inserts only into empty tables (off:
`SPRING_SQL_INIT_MODE=never`). `docker compose down -v` resets everything (deletes all data).