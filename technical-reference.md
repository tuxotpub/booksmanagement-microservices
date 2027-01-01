# Booksmanager – technical reference

The detailed reference for the architecture. New here? Start with the [readme](readme.md).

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

![Tables of author_db and publication_db](docs-images/er-data-model.svg)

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

![Changes over Debezium and saga replies over the OutboxRelay, in both directions](docs-images/arch_messaging.png)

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

![Author I is linked to publication A, which exists, and X, which doesn't](docs-images/seq-saga.svg)

The other direction is the mirror image: `POST /api/admin/books {authors:[I, Z]}` adds I and Z as `PENDING`
(`publication.events`), author-service links the publication on I and doesn't know Z, and its replies (`author.replies`)
confirm I and reject Z.

The life of one reference:

![States of a reference: PENDING, CONFIRMED, REJECTED, removed](docs-images/state-reference-status.svg)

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
([autoscaling](k8s/README.md#autoscaling)); compose can't, there only by hand (`--scale author-service=6`). The gateway balances over the healthy ones. The topics have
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

![Retries, then the dead-letter topic](docs-images/seq-dead-letter.svg)

A dead letter keeps key, value and the `eventType` header, plus `kafka_dlt-*` headers (original topic, partition,
offset, consumer group, exception, stack trace). Until it is handled, the reference on the originating side stays
`PENDING`. Inspect:

```bash
docker compose exec kafka-1 /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka-1:9092 \
  --topic publication.events.DLT --from-beginning --property print.key=true --property print.headers=true
```

To replay after fixing the cause, publish key, value and `eventType` header back to the original topic; the
consumer is idempotent. Watch the DLT (e.g. alert when it is not empty).

## Microservices patterns

### Service discovery

- **No registry:** there is no Eureka or Consul and no discovery client in the services. The platform does it: Docker in compose,
  Kubernetes in the cluster.
- **Service to service:** author-service and publication-service never call each other over HTTP; they exchange
  [Kafka messages](#reference-sync-transactional-outboxes-kafka-in-both-directions), so neither needs the other's address.

**Client → service (through the gateway)**

- Clients know only the gateway's address (compose `:4200`, kind `:14200`). Traefik picks the service by path: `/api/authors` and
  `/api/admin/authors` → author-service, `/api/books` and `/api/admin/books` → publication-service.
- **Compose:**
  - Traefik's Docker provider (`traefik/traefik.yml`) finds the containers through the Docker API, read-only via `socket-proxy`.
  - Only containers labelled `traefik.enable=true` are routed (`exposedByDefault: false`); their `traefik.*` labels hold the routes and the port.
  - It reaches them over the network `bm-backend` and balances over the replicas whose `HEALTHCHECK` is healthy.
- **Kubernetes:**
  - The `HTTPRoute` `api` (`templates/httproutes.yaml`) names the Service of each API; the Service selects the pods by label.
  - Traefik watches the Kubernetes API and balances over the ready pods (`/actuator/health/readiness`).
  - A terminating pod keeps serving for 5 s (`services.preStopSleepSeconds`) while it is taken out of the routing.
- **Scaling:** new replicas are found and removed ones dropped without a configuration change or a gateway restart.

**Service → infrastructure (DNS names)**

- The services get the addresses as environment variables; the host names are resolved by Docker's or the cluster's DNS:
  - PostgreSQL: `DATASOURCE_URL` → `postgres:5432`
  - Keycloak (token keys): `KEYCLOAK_URL` → `keycloak:8080`
  - Redis: `REDIS_HOST` → `redis`
  - Fluent Bit (telemetry): `OTLP_ENDPOINT` → `fluent-bit:4318`
  - Kafka: `KAFKA_BOOTSTRAP_SERVERS` → all three brokers
- **Same names in compose and Kubernetes**, except Kafka: `kafka-1` to `kafka-3` in compose,
  `kafka-broker-<n>.kafka-headless` in the cluster (a headless Service gives each broker its own DNS name).
- **Kafka** has its own discovery on top: a client asks any bootstrap broker for the cluster's metadata, then connects to the
  brokers' advertised addresses.
- **Local run** (`spring-boot:run`): without these variables the defaults point to the ports compose publishes on `localhost`.

### API gateway

- **Traefik** is the single entry point to the APIs: compose http://localhost:4200/api, kind http://localhost:14200/api.
- **Services are not published themselves:** they have no host port in compose, and on Kubernetes the NetworkPolicies let only the gateway and
  the in-cluster job `connect-init` in.
- **Not behind it:** the UIs and Keycloak, each on its own port. The browser loads the UI from there and calls the APIs cross-origin.

**Routes**

- `/api/authors`, `/api/admin/authors` → author-service
- `/api/books`, `/api/admin/books` → publication-service
- `author-service.localhost`, `publication-service.localhost` → the whole service (Swagger UI, actuator); on Kubernetes only with
  `gateway.serviceHosts` (default on)
- Paths without a route → 404
- On Kubernetes also `grafana.localhost` and, if enabled, Kafka UI
- How the gateway finds the instances behind a route: [Service discovery](#service-discovery)

**What it does with an API request (middlewares, in this order)**

- `api-cors`: answers the browser's preflight and allows only the three UI origins. It comes before the limits, because their `429` needs the
  CORS headers too. A new request header or exposed response header of a UI must be added here.
- `security-headers`: `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`
- `api-rate-limit`, `api-limit`: requests per second per client IP and concurrent requests, more get a `429`
  ([Request limits at the gateway](#request-limits-at-the-gateway))
- `compress`: compresses the responses

**What it doesn't do**

- **No authentication:** it passes the `Authorization` header on; each service checks the token and the role itself
  ([Sign-in](#sign-in-keycloak-openid-connect)).
- **No business logic:** it neither combines responses of the two services nor rewrites paths.

**Configuration**

- **Compose:** entry points and providers in `traefik/traefik.yml`, routes and middlewares as `traefik.*` labels in `docker-compose.yaml`.
- **Kubernetes:** Traefik with its `Gateway` in `k8s/kind/traefik-values.yaml`, routes as `HTTPRoute`s and middlewares as Traefik `Middleware`s in
  the chart's `templates/httproutes.yaml`, settings under `gateway.*` in `values.yaml`.
- A change to a route or middleware goes into both.
- **HTTPS:** optional, see [TLS](#tls).
- **Dashboard:** http://localhost:8080/dashboard/ (kind: `:18080`), reachable from the own machine only.
- **Traces and metrics:** every API request's trace starts at the gateway ([Observability of the services](#observability-of-the-services-opentelemetry)).
- Why Traefik: [ADR-6](arc42/chapters/09_architecture_decisions.adoc).

### Load balancing

- **Server-side:** the [API gateway](#api-gateway) spreads the requests over a service's instances. Neither the clients nor the services contain
  load-balancing code.
- **Instances:** three per service, on Kubernetes up to six under load ([Replicas](#replicas)).

**Requests (Traefik)**

- **Round robin:** Traefik's default, every instance has the same weight. It doesn't consider how busy an instance is.
- **No sticky sessions:** any instance can answer any request. The services keep no HTTP session, each request brings its access token, and the
  [cache](#redis-cache) is shared.
- **Only healthy instances** get requests:
  - Compose: Docker's `HEALTHCHECK` decides. An instance that hangs is taken out after 5 failed checks, 15 s apart; one that stops, at once.
  - Kubernetes: the readiness probe decides, after 3 failed checks, 10 s apart.
- **No retry:** a request that hits an instance just as it fails gets an error; the gateway doesn't try another one.
- How instances are found: [Service discovery](#service-discovery).

**Kafka messages**

- Kafka balances these itself: the instances of a service form a consumer group and share each topic's 6 partitions, two each with three instances.
- If an instance starts or stops, Kafka redistributes the partitions.
- All messages with the same key go to the same partition and so are processed in order.
- More than six instances don't help here: the seventh would get no partition.

**Databases**

- Writes aren't balanced: there is one primary server.
- Optionally, lists for users who aren't signed in are read from the [read replica](#read-replica). That splits by kind of request, not by load.

**Limits**

- **The gateway is a single instance** in compose and on kind: if it is down, no API is reachable.
- The UIs and Keycloak also run as one instance each, without load balancing.

### Scalability

- **Horizontal:** a service handles more load with more instances, not with a bigger one. The [gateway](#load-balancing) and Kafka spread the work over them.
- **Each service on its own:** if only the catalog of books is busy, only publication-service gets more instances.

**How to scale**

- **Kubernetes: automatic**, 3 to 6 pods per service by CPU usage (`services.autoscaling.*`, [Autoscaling](k8s/README.md#autoscaling)).
- **Compose: by hand**, e.g. `docker compose up -d --scale author-service=6`; the default is 3 (`x-service-deploy`).

**What makes it possible**

- **Stateless services:** no session and no local data; the state is in PostgreSQL, Kafka and Redis.
- **Safe with several instances:** Flyway serializes the migrations at start-up, and the `OutboxRelay`s take turns through a database lock.
- **Fast start:** the images contain a JDK AOT cache, so a new instance is ready in a few seconds.
- **Graceful stop:** running requests may finish before an instance is removed.

**Relief for the database**

- [Redis cache](#redis-cache): single reads (on by default, under evaluation)
- [Read replica](#read-replica): lists for users who aren't signed in (optional)
- [Connection pool](#database-connection-pool): 10 connections per instance, so more instances also need more of PostgreSQL's `max_connections`
- [Request limits](#request-limits-at-the-gateway): excess requests get a `429` at the gateway instead of overloading the services

**Limits**

- **Six instances per service:** the topics have 6 partitions, so a seventh would serve requests but process no messages
  ([Replicas](#replicas)).
- **PostgreSQL is the bottleneck for writes:** one primary server for both services; it can only get a bigger machine, or each service its own server
  ([Data management](#data-management-database-per-service)).
- **Saga replies don't get faster with more instances:** the relays send one reply at a time, to keep the order.
- **The gateway** runs as one instance and isn't scaled automatically.
- How much load the system takes isn't documented; measure it with the [load tests](#load-tests-gatling).

### Communication

- **Between the services: only asynchronous, over Kafka**, in both directions. There is no synchronous call (HTTP or gRPC) between
  author-service and publication-service.
- **From outside: synchronous** REST over HTTP, through the [API gateway](#api-gateway). A UI that needs data of both services calls both APIs.

**Topics**

- `author.events`: author-service's changes → publication-service
- `publication.replies`: publication-service's replies to them → author-service
- `publication.events`: publication-service's changes → author-service
- `author.replies`: author-service's replies to them → publication-service
- `<topic>.DLT`: messages that could not be processed ([Dead-letter topic](#dead-letter-topic))

**Messages**

- JSON; the header `eventType` names the kind of message: `*Changed` (events), `*Confirmed` and `*Rejected` (replies).
- The Kafka key is the ISNI or ISBN of the author or publication whose change started the exchange, so its messages on a topic stay in order.
- Each service has its own classes for the messages and ignores unknown fields and event types; no shared message library.

**Sending and receiving**

- **Sending:** a message is stored in an outbox table in the same transaction as the change, so none is lost or sent for a change that was rolled back.
  Debezium delivers the events, the service's `OutboxRelay` the replies.
- **Receiving:** one listener and consumer group per topic; the instances of a service share the partitions.
- **At least once:** a message can arrive twice, so processing is idempotent.

**What it means**

- **Independent:** each service answers requests while the other one is down; the messages wait and are processed later.
- **Eventually consistent:** a new reference is `PENDING` until the other service confirms or rejects it. Clients see that `status` in the API.
- **Local copies:** each service stores the referenced details of the other side, so reading needs no call to it.
- Flow, payloads and the saga: [Reference sync](#reference-sync-transactional-outboxes-kafka-in-both-directions).
- Why Kafka in both directions: [ADR-12](arc42/chapters/09_architecture_decisions.adoc).

### Event-driven architecture

- **Services react to each other's events** instead of calling each other: a service announces what changed on its side, and the other one decides
  itself what to do about it. Topics and delivery: [Communication](#communication).

**Events**

- `AuthorPublicationsChanged` (author-service), `PublicationAuthorsChanged` (publication-service): references were added or removed, or the details of
  an author or publication with references changed.
- `*Confirmed`, `*Rejected`: the answer to added references.
- **When:** on create, update and delete, but only if the other service has something to do. An author without publications causes no event.
- **Content:** the public keys of the added, removed and kept references plus the current details, so the receiver needs no query back.
- They are domain events: immutable classes in each service's `domain` package, turned into JSON only in the messaging adapter.

**Example: an author is created with a publication**

- author-service stores the author, the reference as `PENDING` and the event in one transaction, and answers the client at once.
- publication-service receives `AuthorPublicationsChanged`. If it knows the publication, it links the author and replies
  `AuthorPublicationsConfirmed`, otherwise `AuthorPublicationsRejected`.
- author-service receives the reply and sets the reference to `CONFIRMED` or `REJECTED`.

**Rules**

- **Choreography:** no central coordinator; each service knows only its own step of the
  [saga](#saga-pending--confirmed--rejected-choreography--compensation).
- **No echo:** applying a received event publishes no new change event, only the reply, and a reply is never answered. So events can't go round in circles.
- **Order:** kept per key within a topic, not between topics; every step tolerates that.

**Limits**

- **Not event sourcing:** the state is in the tables, and events only report changes to it. They can't be used to rebuild a database.
- **Not a full change feed:** the events cover references only. Another consumer (e.g. a search index) that needs every author or publication would
  need additional events.
- **No timeout:** if an event ends up in the [dead-letter topic](#dead-letter-topic), its reference stays `PENDING` until the event is replayed.
- Why events instead of a synchronous check: [ADR-3](arc42/chapters/09_architecture_decisions.adoc).

### Fault tolerance and circuit breaker

- **Main idea:** the services don't call each other, so the failure of one can't block the other. There is **no circuit breaker**, and
  at the moment none is needed.

**Implemented**

- **Several instances:** if one fails, the others take over ([Load balancing](#load-balancing)). Crashed containers are restarted.
- **Messages wait:** if Kafka or the other service is down, they stay in the outbox tables, PostgreSQL's WAL or Kafka and are processed later.
- **Kafka cluster:** three nodes, one may be down ([Kafka cluster](#kafka-cluster)).
- **Retries, timeouts, request limits, fallbacks:** see [Resilience patterns](#resilience-patterns).
- **Graceful shutdown:** running requests get up to 20 s to finish.

**What happens if … is down**

- **The other service:** reading and saving work; new references stay `PENDING`.
- **Kafka or Debezium:** the same; the messages are delivered afterwards.
- **Redis:** single reads get slower, nothing fails.
- **Keycloak:** nobody can sign in. Requests with a token work only as long as an instance has the signing keys in memory; anonymous reading works.
- **PostgreSQL:** both services fail. This is the most serious single failure.
- **The gateway:** no API is reachable.

**Not implemented and not needed at the moment**

- **Circuit breaker:** it stops calls to a service that keeps failing. With no synchronous calls between the services there is nothing to protect. An earlier
  version had one for its gRPC calls; it went with them ([ADR-9 and ADR-12](arc42/chapters/09_architecture_decisions.adoc)).
- **Retry and fallback for calls between services:** not needed for the same reason.
- **When this changes:** as soon as a service calls another service or an external API synchronously, that call needs a timeout, a circuit breaker and, if it
  can be repeated safely, a retry.

**Not implemented but needed for production**

- **PostgreSQL failover:** a standby that takes over. The [read replica](#read-replica) is none.
- **More than one gateway and Keycloak instance.**
- **Alert for dead letters:** nobody is told when a message lands in a dead-letter topic, and its reference stays `PENDING`.
- **More timeouts** (queries, Keycloak, gateway): see [Resilience patterns](#resilience-patterns).

### Resilience patterns

- One entry per pattern: what there is, and what is missing. What happens when a whole part is down:
  [Fault tolerance](#fault-tolerance-and-circuit-breaker).

**Retry**

- Implemented:
  - Received messages: 2 retries, 1 s apart, then the [dead-letter topic](#dead-letter-topic) (`booksmanager.messaging.*`), so a broken message
    doesn't block the others.
  - Saga replies: the `OutboxRelay` tries again every second until Kafka accepts the reply ([settings](#reply-relay-settings)).
- Not needed: for requests. The gateway and the UIs don't repeat a failed one; the user decides.

**Timeout**

- Implemented:
  - Database: 3 s waiting for a connection (`DB_POOL_TIMEOUT_MS`), 2 s connecting to a server of the read replica's URL
  - Redis: 500 ms each for connecting and for an answer
  - Saga reply to Kafka: 10 s (`booksmanager.outbox.relay.send-timeout`)
- Needed for production:
  - Database queries: there is no limit, so a hanging query keeps its connection.
  - Keycloak's signing keys: Spring Security's default of 30 s is long. If Keycloak hangs, requests with a token can wait that long.
  - Gateway: Traefik by default waits for a service's answer without a limit.

**Rate limiting**

- Implemented: 100 requests per second per client IP and service, short bursts up to 200, more get a `429`
  ([Request limits at the gateway](#request-limits-at-the-gateway)).
- Not needed at the moment: a limit per user. Only librarians sign in, and reading is anonymous.

**Bulkhead** (separate resources, so one overload doesn't take everything down)

- Implemented:
  - At most 300 requests at once per service (`API_MAX_IN_FLIGHT`), so a flood on one leaves the other's share free.
  - Own connection pool per instance, and own memory limit per container.
  - Separate Kafka listeners and consumer groups for events and replies, so they don't block each other.
- Needed if the load grows: a separate connection pool for messages. Requests and Kafka listeners of an instance share 10 connections; if requests
  use them all for several seconds, messages can end up in the dead-letter topic ([Database connection pool](#database-connection-pool)).

**Fallback**

- Implemented: without Redis the database answers; without the read replica the primary does.
- Not needed: substitute answers when the other service is down. Each service reads its own copy of the data.

**Idempotency** (processing something twice does no harm)

- Implemented: for all messages, which makes the retries safe. Creating an author or publication twice gives a `409`, not a duplicate.

**Circuit breaker**

- Not implemented, not needed at the moment: [reasons and when this changes](#fault-tolerance-and-circuit-breaker).

**Resilience library** (e.g. Resilience4j)

- Not used, not needed at the moment: the patterns above come from the configuration of Spring, Kafka, the connection pool and Traefik.

### Data management: database per service

- **Each service owns its data** in its own PostgreSQL database: author-service `author_db`, publication-service `publication_db`.
- **No access to the other database:** a service gets the other side's data only through [Kafka messages](#communication). Besides the owner only
  Debezium connects, to read the `bm.outbox` table's changes.

**Inside a database**

- Schema `bm`: the service's tables and its two outboxes. Schema `bm_aud`: the change history (Hibernate Envers).
- Each service creates and changes its own schema with Flyway at start-up (`db/migration` in the service).
- Tables and columns: [Data model](#data-model).

**Data of the other service**

- **Reference by public key:** author-service stores the ISBN, publication-service the ISNI. There is no foreign key across databases, and database
  ids never leave a service.
- **Local copy:** the referenced details (e.g. title, name) are stored with the reference. The copy is read-only for clients; only the owner's
  messages update it.
- **No shared transaction:** each service commits only to its own database. The [saga](#saga-pending--confirmed--rejected-choreography--compensation)
  brings the two into line afterwards.
- **No join across services:** a UI that needs data of both calls both APIs.

**One server, separate databases**

- Both databases are on the same PostgreSQL server (`postgres`), which saves resources; Keycloak has its own database there too.
- **Shared limits:** if the server is down, both services are affected, and they share its connections
  ([Database connection pool](#database-connection-pool)).
- **Separation by configuration only:** both services log in as the superuser `postgres`, so PostgreSQL itself wouldn't stop one from opening the
  other's database. The Helm chart can give each database its own login (`postgres.databases.<name>.username` / `password`), compose can't yet.
- **Moving a database to its own server** needs no change to the service's code, only to the deployment: `DATASOURCE_URL` (fixed in the chart's
  `templates/services.yaml`), the address in the Debezium connector, and `wal_level=logical` on the new server. The data has to be moved too.
- Optional for reading: [Read replica](#read-replica) and [Redis cache](#redis-cache).
- Why a database each: [ADR-1](arc42/chapters/09_architecture_decisions.adoc).

### Observability of the services

- **Three signals in one place:** logs, metrics and traces of both services are linked in Grafana (http://localhost:3000, kind
  http://grafana.localhost:14200).
- **One agent:** the services know only Fluent Bit, which passes everything on. Another backend needs no change to the services.
- Settings, queries and details: [Observability of the services (OpenTelemetry)](#observability-of-the-services-opentelemetry).
- The cluster itself is a topic of its own: [Observability of Kubernetes](#observability-of-kubernetes).

**Logs**

- Implemented:
  - JSON lines on stdout, collected by Fluent Bit and stored in Loki.
  - Every line of a request or message carries a `correlationId`, and the `traceId` if it is traced. A client can set the id with `X-Request-Id`; the
    response returns it.
  - INFO lines name authors and publications by ISNI or ISBN only, without names or emails.
- Not implemented: in compose the logs of the other containers (Traefik, Keycloak, Kafka, PostgreSQL) are not in Loki, only in `docker compose logs`.
- Known gap: a failed lookup by email (`GET /api/authors/email/{email}`, 404) writes the address into the log (WARN).

**Metrics**

- Implemented:
  - Requests, errors and response times per route, JVM, connection pool, Kafka and cache, sent every 15 s and stored in Prometheus.
  - The gateway's metrics.
  - A dashboard "Books management: services overview".
- Not implemented:
  - Metrics from inside PostgreSQL, Redis and the Kafka brokers (e.g. slow queries, disk use of the topics).
  - Business metrics (e.g. number of `PENDING` references, authors created per day).

**Traces**

- Implemented:
  - A trace starts at the gateway and continues in the service, stored in Tempo.
  - Saga replies: sending and processing are in the same trace.
  - `dev` and `stage` record every request, `prod` 10 %.
- Not implemented:
  - **Change events:** the trace ends at the outbox. The other service starts a new one, because Debezium passes no trace context on, so a saga can't
    be followed in a single trace.
  - Database queries don't appear as steps of a trace.
  - The UIs send no traces: what happens in the browser is not visible.

**Health**

- Implemented: every service reports its state at `/actuator/health`; Docker, Kubernetes and the gateway act on it ([Load balancing](#load-balancing)).

**Needed for production**

- **Alerts:** there are none; somebody has to look at Grafana. Most important: dead letters, server errors, exhausted connection pool, a service or
  PostgreSQL down.
- **A production backend:** `lgtm` is one container for development and demo, with the login `admin`/`admin`.
- **Retention:** how long logs, metrics and traces are kept is not set; the image's defaults apply.
- **Trace across change events**, to follow a saga from end to end: useful, not essential. Until then the logs help only partly: a search for
  the ISNI or ISBN finds the change and a rejection, but a successful confirmation is logged only at DEBUG.

### Observability of Kubernetes

- **What it answers:** is the cluster healthy? Nodes, pods, restarts, resources. What the services do is in
  [Observability of the services](#observability-of-the-services).
- **Kubernetes only:** the Helm chart adds it; compose has no counterpart.
- **Own collectors:** two OpenTelemetry Collectors, `otel-agent` on every node and one `otel-cluster`. Fluent Bit isn't involved.
- **Same backend:** both send to `lgtm`; Grafana has a separate dashboard "Books management: Kubernetes".
- Rights, queries and how to switch it off: [k8s/README.md](k8s/README.md#observability-of-kubernetes).

![Telemetry of Kubernetes over two OpenTelemetry Collectors to Grafana](docs-images/arch_observability_kubernetes.png)

**Metrics**

- Implemented:
  - CPU, memory, network and disk of nodes, pods and containers, read from the kubelet every 30 s.
  - State of the workloads from the Kubernetes API: node conditions, pod phases, restarts, requests and limits, wanted and available replicas.
- Not implemented:
  - Metrics from inside the control plane (API server, etcd, scheduler).
  - The service mesh's metrics ([Service mesh](#service-mesh)).

**Logs and events**

- Implemented:
  - The logs of all containers in the cluster except the two services' (and `otel-agent`'s own), e.g. Kafka, PostgreSQL and `kube-system`.
  - Kubernetes events (e.g. a pod that can't be scheduled), stored in Loki like logs.
- Not implemented: the API server's audit log (who changed what in the cluster).

**Traces**

- Not implemented: the API server and the kubelet send none.

**Access**

- Implemented: both collectors only read, and can't read Secrets or ConfigMaps.
- Limit: `otel-agent` doesn't check the kubelet's certificate, because it is self-signed on kind.

**Needed for production**

- **Alerts:** there are none here either. Most important: node not ready, missing replicas, repeated restarts, memory near its limit, disk nearly full.
- **A backend outside the cluster:** `lgtm` runs in the cluster it watches. If the cluster fails, its monitoring fails too.

### Security

- **In short:** everybody can read, only librarians can change something. Keycloak does the login, and each service checks every token itself.
- Login flow, users and demo login: [Sign-in](#sign-in-keycloak-openid-connect).

**Authentication (authN): who is it?**

- Implemented:
  - **OAuth2 / OpenID Connect** with Keycloak. The UIs use the authorization code flow with PKCE and never see the password.
  - **Account protection** in Keycloak: lock after repeated wrong passwords, at least 8 characters, no self sign-up.
- Not implemented: a second factor (MFA) for librarians. Recommended for production; Keycloak supports it.

**JWT (access token)**

- Implemented:
  - Each service checks signature, issuer, expiry and audience (`bm-api`) without asking Keycloak on every request.
  - Short-lived: 5 minutes, renewed by the UI, which keeps it in the browser's memory only.
- Limit: an issued token can't be revoked. A librarian who loses the role can still make changes for up to 5 minutes.

**Authorization (authZ) and RBAC: what may they do?**

- Implemented:
  - One realm role, `librarian`. The rules are per URL (`SecurityConfig` of each service): `/api/admin/**` needs the role, everything else is public.
  - No token → `401`, no role → `403`.
- Not needed at the moment: finer roles, or rules per record (e.g. authors editing their own data). Authors are data, not users.

**Between the services and the infrastructure**

- Implemented:
  - Separate networks in compose and NetworkPolicies on Kubernetes: a container reaches only what it needs.
  - **mTLS** on Kubernetes, optional and off by default: `MESH=1` (Istio) encrypts all traffic between the pods, without a change to the services
    ([details](k8s/README.md#mutual-tls-inside-the-cluster-istio-ambient)).
- Not implemented:
  - mTLS in compose.
  - A login for Kafka and Redis: whoever is in their network can read and write.
  - An own identity per service: the pods share one ServiceAccount, so the mesh encrypts but doesn't check which service is calling.
- Not needed at the moment: tokens between the services. They don't call each other over HTTP.

**API keys**

- Not implemented, not needed at the moment: reading is public, and changes come from people who sign in. For another system as a client, OAuth2 client
  credentials in Keycloak would fit better; the E2E tests already work that way (client `bm-e2e`).

**Secrets management**

- Implemented:
  - The services get passwords as environment variables; `stage` and `prod` have no default, so a missing one stops the start.
  - On Kubernetes they are in `Secret`s.
- Not implemented: a secrets store (e.g. Vault, External Secrets or Sealed Secrets) and regular rotation. The development passwords are in Git, in
  `docker-compose.yaml`, the chart's `values.yaml`, `debezium/` and the realm file.

**Protection of the API and the UIs**

- Implemented:
  - HTTPS, optional ([TLS](#tls)); CORS for the three UI origins only; [request limits](#request-limits-at-the-gateway); security headers.
  - Input is validated, and error messages contain no internals.
  - The services run without root rights.
- Not implemented: a Content Security Policy for the UIs.

**Audit**

- Implemented: Hibernate Envers keeps every earlier state of authors and publications (`bm_aud`), with the time.
- Not implemented: **who** made a change. The columns `created_by` and `updated_by` exist but are never filled.

**Needed for production**

- HTTPS everywhere outside, and encrypted traffic inside (e.g. the mesh).
- Real secrets from a secrets store; remove the demo user and the client `bm-e2e`, and change Keycloak's `admin`/`admin`.
- An own database login per service instead of the superuser ([Data management](#data-management-database-per-service)).
- A login with access rights for Kafka.
- Recording who made a change.
- Automatic checks of dependencies and images for known vulnerabilities: the pipelines have none.
- Known risks: [arc42, chapter 11](arc42/chapters/11_risks_and_technical_debt.adoc).

### Service mesh

- **What it is:** a layer in the cluster that takes care of the traffic between the pods (encryption, rules, retries, traces), so the applications don't have to.
- **Here:** Istio, **optional, off by default and under evaluation**, used only to encrypt. On kind: `MESH=1 k8s/kind/up.py`.
- Setup, checks and open questions: [k8s/README.md](k8s/README.md#mutual-tls-inside-the-cluster-istio-ambient).

**Implemented**

- **mTLS between all pods** of the application and the gateway: HTTP, Kafka, PostgreSQL and telemetry. Unencrypted connections are rejected (`STRICT`).
- **Certificates** are issued and renewed by Istio, nobody has to manage them.
- **Ambient mode:** one proxy per node (`ztunnel`) instead of one in every pod. The services need no change.
- **Check:** `k8s/kind/check-mesh.py` shows which connections are encrypted.
- It also works with Argo CD (`GITOPS=...` together with `MESH=1`).

**Limits**

- Ports that the browser reaches directly (UIs, Keycloak, Mailpit) also accept unencrypted connections; for the UIs and Keycloak there is [TLS](#tls).
- With the mesh on, the NetworkPolicies still check who connects, but no longer to which port.
- It costs memory and some response time; how much has not been measured yet.

**Not implemented**

- **Access rules by identity** (`AuthorizationPolicy`, e.g. only the gateway may call author-service): all pods share one ServiceAccount, so the mesh can't tell them
  apart.
- **Traffic control** (retries, timeouts, circuit breaker, splitting traffic for canary releases): needs an additional proxy (waypoint).
- **The mesh's metrics in Grafana:** only the check script reads them.
- **High availability of Istio:** its control plane (`istiod`) runs once.
- **In compose:** there is no mesh, the traffic between the containers is unencrypted.

**Is it needed?**

- **Not at the moment:** there are only two services and no calls between them. Discovery, load balancing and limits come from Kubernetes and the
  [gateway](#api-gateway), and traces from the services.
- **For production:** useful if traffic inside the cluster has to be encrypted. Then one ServiceAccount per component with `AuthorizationPolicy`s, and at least two
  `istiod`, should come with it. The alternative is TLS set up separately in Kafka, PostgreSQL and every service.
- **Traffic control** becomes interesting only when services call each other over HTTP.

### Containerization

- **Everything runs in containers:** both services, the UIs and the infrastructure. The same images run in compose and on Kubernetes; only the configuration
  differs.
- How they are started and delivered: [Deployment](#deployment).

**Images**

- Implemented:
  - **One image per service and UI:** `bm/author-service`, `bm/publication-service`, `bm/frontend-spa`, `bm/frontend-spa-react`, `bm/shell`,
    `bm/authors-mfe`, `bm/publications-mfe`.
  - **Built in stages:** one stage compiles, the final image holds only the result. Java, Maven or Node aren't needed on the machine.
  - **Layers:** libraries and application code are separate, so a code change doesn't copy the libraries again. Maven's downloads are cached between builds.
  - **Small base images:** Alpine with a Java runtime for the services, with nginx for the UIs.
  - **Fast start:** the services' images contain a JDK AOT cache, recorded during the build.
  - Both services' Dockerfiles are the same except for name and port.
- Not implemented:
  - Fixed base images: the Dockerfiles name a version (e.g. `nginx:1.29-alpine`) but no digest, so a later build can get a different base.
  - A version per release: local images are always `1.0`; only the GitOps pipelines tag by commit.
  - Images for ARM: each build is only for the platform it runs on.
  - Signed images and a list of their contents (SBOM).
- Limit: the service images are large, about 660 to 690 MB. The AOT cache takes around 140 MB of that.

**Configuration**

- Implemented: everything that differs per environment comes from environment variables, also for the UIs (`config.js` is written at start). So one image fits
  all environments.

**Running containers**

- Implemented:
  - **Health check** in the services' images; Kubernetes uses its own probes.
  - **Limits:** CPU and memory in compose, memory on Kubernetes. The Java heap is set to fit.
  - **Clean stop:** the service gets the stop signal directly and finishes running requests.
  - **Nothing stored inside** the services' containers; data is in volumes of PostgreSQL and Kafka. Logs go to stdout.
- Not implemented: health checks for the UI containers in compose.

**Container security**

- Implemented:
  - The services run as the user `spring`, not as root. On Kubernetes also with a read-only file system and without extra Linux capabilities.
  - Traefik has no direct access to the Docker socket, only a filtered, read-only proxy.
- Not implemented:
  - The same hardening for the services in compose (read-only file system, no extra capabilities).
  - UI images without root: nginx starts as root there.
  - A scan for known vulnerabilities ([Security](#security)).

**Needed for production**

- A scan of the images, base images fixed by digest with regular updates, and a version tag per release.
- UI containers without root rights.
- Not needed at the moment: ARM images and signing. Smaller service images would be nice but aren't urgent.

### Deployment

- **Two ways to run the same stack:** Docker Compose (development, staging) and Kubernetes (a local kind cluster, Helm). There is no production environment
  yet.
- Commands: [Run](#run), [k8s/README.md](k8s/README.md). Design: [arc42, chapter 7](arc42/chapters/07_deployment_view.adoc).

**Docker**

- Implemented:
  - One image per service and UI ([Containerization](#containerization)).
  - `docker compose up -d --build` starts everything, with CPU and memory limits per container.
- Limit: compose runs on one machine. If it fails, everything is down.

**Kubernetes**

- Implemented:
  - One Helm chart for the whole application; also installable without Helm (`k8s/kubectl/up.py`).
  - **Rolling update** (the Kubernetes default): new pods must be ready before old ones go, and those finish their running requests first.
  - Health probes, [autoscaling](#scalability), a disruption budget and spreading over the nodes for the two services.
- Not implemented:
  - A real cluster (cloud or own servers): so far only kind, on one machine.
  - PostgreSQL with failover and backups.
- Not needed at the moment: blue-green or canary releases. The rolling update is enough until there are real users.

**CI (build and test)**

- Implemented, in GitHub Actions and GitLab CI with the same steps:
  - Backend: build, unit and integration tests. UIs: lint, tests, build. Helm chart: rendered with every environment.
  - E2E tests as a separate pipeline, also for Jenkins.
- Limits:
  - **GitHub runs only when started by hand** at the moment; the automatic triggers are commented out.
  - Style and test coverage of the backend are reported but don't fail the build.

**CD (delivery)**

- Implemented:
  - **GitOps to Kubernetes:** the pipeline pushes the images, tagged with the commit, and writes the tag into `k8s/argocd/envs/<env>.yaml`. Argo CD
    follows this file and updates the cluster; the pipeline needs no access to it.
  - **Rollback:** revert the deploy commit in Git.
  - **Staging:** Jenkins copies the images to a server over ssh and starts compose there, after an approval.
- Limits:
  - **Switched off on GitHub**, where the repository is: the jobs that publish images and deploy are disabled, as there is no registry to push to. In the
    GitLab pipeline they are enabled; it can be tried with a local GitLab (`ci/local/setup.py`).
  - Not used for real yet: both environment files (`github.yaml`, `gitlab.yaml`) still have an empty image tag.
  - Jenkins always uses the image tag `1.0` and skips the tests by default, so a rollback means building the old version again.

**Deploying the services independently**

- Possible by design: own image, own database, and messages wait while the other service restarts.
- Not implemented: the pipelines build and deploy all images together with one tag, from one repository. Changes to the messages would also need to stay
  compatible with the other service's old version.

**Needed for production**

- A cluster on several machines, and a registry with the publish and deploy jobs switched on.
- Automatic pipelines for every change.
- **Flyway migrations for existing data:** until now every schema change edits `V1__init_schema.sql`, and the database is created anew.
- Backups of PostgreSQL, with a tested restore.
- Secrets outside Git and checks for known vulnerabilities ([Security](#security)).

### Testing strategy

- **Idea:** many fast tests close to the code, few slow ones through the whole system. Only the E2E and load tests need the running stack; `./mvnw clean verify`
  needs neither Docker nor a database.
- Both services have the same tests, one in Java, the other in Kotlin.

**Implemented: the services, from small to large**

- **Unit tests:** domain, use cases, mappers, listeners and the reply relay, each on its own with the rest mocked.
- **Web tests:** controllers with their JSON, validation and error responses.
- **Integration tests:** the whole service with an in-memory H2 database, including the steps of the saga. Messages are handed to the listeners directly, without Kafka.
- **API tests over HTTP** (`*ControllerTestIT`): every endpoint with the real security rules (`401`, `403`), with test tokens instead of Keycloak.
- **Architecture tests** (ArchUnit): the build fails if, for example, the domain uses Spring or one adapter uses another.

**Implemented: the whole system**

- **UI tests:** each of the three UIs has its own unit tests and lint.
- **E2E tests** (Playwright): a real browser against the full stack with Keycloak, Kafka, Debezium and PostgreSQL, including the saga
  ([details](#end-to-end-tests-playwright)).
- **Load test** (Gatling): reading the catalog with rising load; it fails if answers get too slow or too many requests fail ([details](#load-tests-gatling)).
- **Helm chart:** rendered with every environment (`ci/check-charts.py`).

**When they run**

- CI pipeline: everything except E2E and load tests ([Deployment](#deployment)). On GitHub only when started by hand.
- E2E: an own nightly pipeline; on GitHub also by hand only at the moment.
- Load test: by hand only.

**Not implemented**

- **PostgreSQL and Kafka in the service tests** (e.g. with Testcontainers): the tests use H2 and no broker. An error that occurs only on PostgreSQL, or in the Debezium
  path, shows up only in the E2E tests.
- **Contract tests** for the Kafka messages: each service has its own message classes, and no test notices if one side changes a field the other needs.
  Only the E2E tests would.
- **E2E for all UIs:** by default they run against the Angular SPA only; the React SPA and the micro-frontends have to be chosen by hand.
- **Outage tests:** nothing checks automatically what happens if Kafka, PostgreSQL or an instance fails ([Fault tolerance](#fault-tolerance-and-circuit-breaker)).
- **Load on writes and the saga:** the load test only reads.
- **Security and accessibility tests.**
- **A binding coverage limit:** 80 % is checked for the use cases and inbound adapters, but only reported.

**Needed for production**

- Service tests on PostgreSQL: the most useful next step, because production won't use H2.
- Contract tests, as soon as the services are deployed independently.
- E2E tests before each deployment, not only at night, and a run per UI.
- An outage test of the most important cases.
- Not needed at the moment: a load test in the pipeline. Shared CI machines give no reliable numbers.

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
| kind (`TLS=1 k8s/kind/up.py`): optional | Traefik (APIs, `*.localhost` hosts), the UIs' nginx, Keycloak; see [k8s/README.md](k8s/README.md#https) | traffic inside the cluster, Mailpit, Traefik dashboard, Headlamp |

For the traffic inside the cluster (Kafka, PostgreSQL, OTLP, …) there is a second option with its own certificates, Istio's mutual
TLS (`MESH=1`): [k8s/README.md](k8s/README.md#mutual-tls-inside-the-cluster-istio-ambient).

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

## Observability of the services (OpenTelemetry)

Centralised logs, metrics and traces with one agent, **Fluent Bit** (`observability/fluent-bit/`, used by compose and the
Helm chart alike):

![Telemetry from the services and Traefik over Fluent Bit to Grafana](docs-images/arch_observability_services.png)

`lgtm` (`grafana/otel-lgtm`) is a development/demo backend with **Grafana** and the three linked data sources
(http://localhost:3000, kind http://grafana.localhost:14200, `admin`/`admin`). In production Fluent Bit's outputs point at
Tempo/Mimir/Loki (or a vendor); the services don't change.

The nodes, pods and events of the cluster are collected separately: [Observability of Kubernetes](#observability-of-kubernetes).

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

![Sign-in with PKCE, then a request with the token](docs-images/seq-sign-in.svg)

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