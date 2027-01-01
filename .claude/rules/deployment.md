---
paths:
  - "**/Dockerfile"
  - "**/.dockerignore"
  - "docker-compose*.yaml"
  - "traefik/**"
  - "keycloak/**"
  - "debezium/**"
  - "observability/**"
  - "docker/**"
  - "Jenkinsfile"
---

# Docker deployment (compose, Traefik, Keycloak, Kafka, Jenkins)

**A change here usually needs the symmetric change in the Helm chart** (`.claude/rules/kubernetes-ci.md`; agent
`deployment-parity-checker`).

## Service images

Each service has a multi-stage `Dockerfile` whose **build context is the repository root** (`docker build -f
author-service/Dockerfile .`; compose sets `context: .`), because the builder compiles the reactor (`-pl <service> -am`).
No local `./mvnw package` is needed before `docker compose build`. Tests are skipped in the image build. Stages:

1. `build`: JDK image (glibc, build stage only), the Maven wrapper, `~/.m2` as a
   BuildKit cache mount (`id=booksmanagement-m2`, `sharing=locked`: compose builds both services in parallel, and a
   shared unlocked cache once corrupted the wrapper's Maven download).
2. `extract`: `java -Djarmode=tools -jar … extract --layers` splits the boot jar into dependency and application layers.
3. runtime: JRE alpine, non-root `spring` user, actuator-based `HEALTHCHECK`, `JAVA_OPTS` (default `-Xmx256m`). A
   training run (`-XX:AOTCacheOutput` + `-Dspring.context.exit=onRefresh`, with a PostgreSQL URL it never connects to: H2 is test-only) creates a JDK 25 AOT cache
   used at start-up via `-XX:AOTCache` (~3.3 s instead of ~8.7 s container start, at the cost of ~150 MB of image).
   `spring.context.exit` only works as a `-D` system property, not as an env var.

The root `.dockerignore` keeps `frontend-spa/`, `frontend-spa-react/`, `frontend-mfe/`, the compose file, `debezium/`, `target/`, `.git`, IDE
files etc. out of the context. **If you add a module, add its pom/src `COPY` lines to both Dockerfiles.**

Both services run with 3 replicas (`x-service-deploy`; chart: `services.replicas`, autoscaled up to 6), so they have **no `container_name`**:
address them by service name (`docker compose logs author-service`), containers are
`booksmanagement-microservices-author-service-<n>`. Traefik balances over the healthy ones. Anything scheduled or run at
start-up must tolerate several instances.

**Resource limits:** every container in `docker-compose.yaml` has `deploy.resources.limits` (CPU + memory); a new container
needs them too. The memory limits equal the chart's (`resources` in `values.yaml`): change both. JVM heaps
(`JAVA_OPTS`, `KAFKA_HEAP_OPTS`, Connect's `HEAP_OPTS`) must fit into them. The chart sets no CPU limits.

## The three UIs

All three are **outside the API gateway**, as if hosted elsewhere: static files served by the image's own nginx on its own
host port (bound to `BM_PUBLIC_IP`), network `bm-ui`, no Traefik labels.

| UI | Containers | Origin (compose) | Port / origin variables |
|---|---|---|---|
| micro-frontends (`frontend-mfe/Dockerfile`, one target each) | `shell`, `authors-mfe`, `publications-mfe` | http://localhost:4300 | `BM_MFE_HTTP_PORT` / `BM_MFE_ORIGIN` |
| Angular SPA (`frontend-spa/Dockerfile`) | `frontend-spa` | http://localhost:4400 | `BM_SPA_HTTP_PORT` / `BM_SPA_ORIGIN` |
| React SPA (`frontend-spa-react/Dockerfile`) | `frontend-spa-react` | http://localhost:4500 | `BM_REACT_HTTP_PORT` / `BM_REACT_ORIGIN` |

- The browser calls the APIs **cross-origin** at `BM_API_URL` (default `http://localhost:${BM_HTTP_PORT:-4200}/api`,
  `x-ui-environment`). `docker/bm-config.py`, the `ENTRYPOINT` of the SPA and shell images, writes `config.js` from
  `BM_API_URL`/`BM_AUTH_URL`, then execs nginx's own `/docker-entrypoint.sh`, so those images carry `python3`.
- Traefik's `api-cors` middleware (on the `/api` routers) answers the preflight and allows only the three origins. **A new
  request header or exposed response header a UI uses must be added to that middleware** (and to the chart's). A new UI
  origin goes into `api-cors`, the keycloak container's environment and the realm file.
- **Security headers, gzip and caching are in the nginx configurations** (`docker/nginx*.conf*`), the same in all three:
  `add_header` only at server level (a location with its own would drop them), `Cache-Control` through a `map`.
  `X-Frame-Options` is SAMEORIGIN, not DENY: keycloak-js' silent SSO check frames the UI's `silent-check-sso.html`.
- The remotes have no host port: the shell's nginx proxies `/mfe/<name>/` to them (prefix stripped), so shell and remotes
  are same-origin. `docker/nginx-shell.conf.template` is rendered at start from `BM_AUTHORS_MFE_URL`/
  `BM_PUBLICATIONS_MFE_URL` (defaults in the Dockerfile). Names are resolved per request: a remote that is down gets a
  502, any other `/mfe/...` path a 404; either way the shell shows "not available". **A new remote needs a location there
  and its URL variable** (Dockerfile and the chart's `templates/frontends.yaml`).

`portainer` (profile `tools`) is optional: `docker compose --profile tools up -d portainer`, https://localhost:9443. It has
the Docker socket read-write (root on the host): never start it by default or publish it beyond the loopback.

## Traefik (API gateway)

`traefik:v3.6`, static config `traefik/traefik.yml`, routing via `traefik.*` container labels, published on
`${BM_HTTP_PORT:-4200}`, **for the APIs only**: `/api/authors` + `/api/admin/authors` → author-service, `/api/books` +
`/api/admin/books` → publication-service; any other path is a 404 (the UIs are not behind it).
`author-service.localhost` / `publication-service.localhost` route a whole service (Swagger UI, actuator). The services
publish no host ports.

- `exposedByDefault=false`: **a new container behind the gateway needs `traefik.enable=true` + routers.**
- Traefik reads the Docker API through `socket-proxy` (read-only, `CONTAINERS`/`EVENTS` only, on an internal network), never the socket.
- Dashboard on 127.0.0.1:8080 (`/dashboard/`). The shared middlewares `security-headers@docker`/`compress@docker`/`api-cors@docker`/`api-rate-limit@docker`/`api-limit@docker`
  are defined on the traefik container. `api-cors` allows the `Authorization` header.
- `api-limit` (`API_MAX_IN_FLIGHT`, chart `gateway.maxInFlightRequests`): concurrent requests per API router, more get a 429. `api-rate-limit`
  (`API_RATE_LIMIT`/`API_RATE_BURST`, chart `gateway.rateLimit`): requests per second per client IP. **Keep both after `api-cors`**, else
  the 429 has no CORS headers.
- Traefik skips containers whose Docker `HEALTHCHECK` is not healthy. Services run with `SERVER_FORWARD_HEADERS_STRATEGY=framework`.

## HTTPS (`docker-compose.tls.yaml`, optional)

An override of `docker-compose.yaml` (chart: `tls.enabled`), certificate from `certs/create.py`. It repeats the public URLs with
`https://`: **a new or changed `http://${BM_PUBLIC_HOST…}` in `docker-compose.yaml` needs its counterpart there**, a new router on
`web` its `tls` label, a new UI its port 443. Traefik gets the certificate through the file provider (`traefik/tls`
mounted over the empty `traefik/dynamic`). Check: `docker compose -f docker-compose.yaml -f docker-compose.tls.yaml config`.

## Networks (split by tier; a container joins only the networks it talks on)

`bm-edge` (traefik only: publishes its host ports), `bm-ui` (the five UI containers), `bm-backend` (traefik + both services, `internal`), `bm-author-data`/`bm-publication-data` (service + `postgres` +
`postgres-replica` + `connect`, which reads both WALs), `bm-messaging` (kafka-1..3, connect, connect-init, kafka-ui, both services), `bm-identity` (keycloak, mailpit,
both services), `bm-keycloak-data` (keycloak + `postgres`, internal), `bm-cache` (redis, both services), `bm-tools` (portainer) and `socket-proxy`. Traefik is the only way in to the
services: no UI container can reach Traefik, the services, DBs, Kafka or Connect (the browser calls the APIs). The data and messaging networks aren't
`internal` because PostgreSQL, Kafka and Connect publish loopback ports for local tooling (Docker ignores published ports
on internal-only containers). `providers.docker.network` is `bm-backend` (hence the fixed `name:`s in compose). A container
routed over another network needs the label `traefik.docker.network`.

## PostgreSQL

Compose runs **one server, `postgres`** (loopback port 5432, volume `postgres-data`), for everything that needs PostgreSQL. **Every
service keeps its own database with its own schemas**: `author_db` and `publication_db` (each `bm` + `bm_aud`, from its
Flyway migration), `keycloak` (own login, no access to the other two). Never let services share a database or schema.
- The inline config `postgres-init` creates databases and logins, on an empty volume only. A new service that needs
  PostgreSQL: add its database there, then `docker compose down -v` (or create it by hand).
- The chart does the same (`templates/postgres.yaml`, `postgres.databases`): a new database goes into both.
- The connectors' heartbeat (`pg_logical_emit_message`) is needed: replication slots are per database but the WAL is per
  server, so the slot of an idle database would hold back the WAL the others write.

- `postgres-replica` (profile `replica`, loopback 5433) is an optional read replica; the services use it with `DB_REPLICA_ENABLED=true`. Chart:
  `postgres.replica.enabled`. Its start script is in compose (`postgres-replica-start`) and in `templates/postgres-replica.yaml`: keep both equal, and its
  `max_connections` at least the primary's. Its login comes from `postgres-init` (empty volume only). Never add a replication slot for it.

## Keycloak, Kafka, Debezium

- `keycloak` (`quay.io/keycloak/keycloak`, production mode `start --import-realm`, own origin
  `http://${BM_PUBLIC_HOST:-localhost}:${KEYCLOAK_HTTP_PORT:-8180}` = `KC_HOSTNAME`, not behind Traefik; health on
  management port 9000, checked with bash `/dev/tcp` since the image has no curl; database `keycloak` on `postgres`), and `mailpit`
  (Keycloak's SMTP for password-reset emails, UI on 8025). The UI containers get `BM_AUTH_URL` (written into `config.js`).
  The realm is imported on first start only (after changing it delete the realm in the admin console and restart Keycloak).
- `kafka-1`, `kafka-2`, `kafka-3` (KRaft, each broker + controller, shared settings in `x-kafka-environment`/`x-kafka-broker`;
  volumes `kafka-<n>-data` with a fixed `CLUSTER_ID` so the formatted storage is reused; host ports 29092-29094; replication
  factor 3, `min.insync.replicas` 2: one node may be down), `connect` (`quay.io/debezium/connect`, REST on 8083) and `connect-init` (curl: it `PUT`s both outbox
  connector configs once Connect and both services are healthy, then exits).
- `kafka-ui` (Kafbat UI, pinned) is optional: `docker compose --profile kafka-ui up -d kafka-ui`, 127.0.0.1:`${KAFKA_UI_HTTP_PORT:-8090}`. No
  login and it can delete topics: never publish it beyond the loopback. Chart: `kafkaUi.enabled` (default false).
- Both services get `KAFKA_BOOTSTRAP_SERVERS` with all three brokers. `postgres` runs with `wal_level=logical` (compose
  `command`); `connect-init` registers `author-outbox-connector` and `publication-outbox-connector` (`debezium/`) once
  Connect and both services (their Flyway migrations) are healthy.

## Redis (cache, under evaluation)

`redis` (loopback 6379, no login, nothing on disk) is on by default; `CACHE_TYPE=none` switches the services' cache off. Chart:
`redis.enabled=false` leaves it out and sets `CACHE_TYPE=none`. The tests run with `none`. Never make a service depend on it (`depends_on`, health): without it the database answers.

## Observability of the services (fluent-bit, lgtm)

`fluent-bit` (`fluent/fluent-bit`, pinned, config `observability/fluent-bit/`, shared with the chart) is the services' only
telemetry endpoint, network `bm-observability`:
- traces + metrics: `OTLP_ENDPOINT=http://fluent-bit:4318` → `lgtm:4318`. OTLP/HTTP on loopback `${OTLP_HTTP_PORT:-4318}`
  for services run with `spring-boot:run` (whose compose support starts `fluent-bit` and `lgtm`).
- logs: the services log ECS JSON to stdout (`LOGGING_STRUCTURED_FORMAT_CONSOLE`); fluent-bit tails
  `${DOCKER_CONTAINERS_DIR:-/var/lib/docker/containers}` (json-file driver) and keeps the containers whose logging tag is
  `bm.<service>` (from the compose service label, the same for all replicas; `x-service-logging`: a new service needs `logging: *service-logging`) → Loki `lgtm:3100`. Labels `job`,
  `service_name`, `service_namespace`; `level`, `trace_id`, `span_id`, `correlationId` are structured metadata (Grafana's
  trace ↔ log links need `trace_id` there). Read positions: volume `fluent-bit-state`.
- Its OTLP input rejects a whole metrics push (400) if one histogram has no bucket bounds: `HistogramBucketsMeterFilter`.

`lgtm` (`grafana/otel-lgtm`, pinned): Grafana on 127.0.0.1:`${GRAFANA_HTTP_PORT:-3000}`, volume `lgtm-data` = `/data`.
Traefik exports to it directly (`tracing`/`metrics` in `traefik/traefik.yml`; `dashboard` entry point excluded).
Dashboards: `observability/grafana/dashboards/*.json`, provider `observability/grafana/dashboards.yaml`, mounted below
`/otel-lgtm/grafana/conf/provisioning/dashboards/`; the chart takes the same files through the symlink `files/grafana`.
Data sources (uids `prometheus`, `tempo`, `loki`) come with the image. Metric names follow the OpenTelemetry semantic
conventions as Prometheus translates them (`http_server_request_duration_seconds_bucket`, labels `service_name`,
`http_route`, `job`, `instance`).

## Jenkins (staging over ssh)

The `Jenkinsfile` builds (`./mvnw package`, optionally `verify`) and builds the images of `docker-compose.yaml` on the
agent. After an approval (`approvers`) it deploys to a staging server over ssh: it copies the compose file and what
it mounts (`traefik/`, `keycloak/`, `debezium/`, `observability/`) to `deploy_dir`, transfers the `bm/*` images (`docker save | ssh …
docker load`; the others are pulled there) and runs `docker compose up -d --no-build` (`docker_services`: only some). There is no source tree or registry on the server.

Public URLs: compose takes `BM_PUBLIC_HOST` (default `localhost`). It sets Keycloak's `KC_HOSTNAME`, the issuer URI, the
UIs' API/Keycloak URLs, the CORS origins, and `BM_SPA_ORIGIN`/`BM_REACT_ORIGIN`/`BM_MFE_ORIGIN` on the keycloak container (the realm
file uses them as `${…:default}` placeholders in `bm-ui`'s redirect URIs and web origins, resolved by Keycloak on
import). `BM_PUBLIC_IP` is the bind address of the browser-facing ports 4200/4300/4400/4500/8180 (default `DOCKER_IP`). Jenkins
sets them to `public_host` (default the server) and `0.0.0.0`. The tooling ports (DBs, Kafka, Connect, Mailpit) stay on `DOCKER_IP`.
