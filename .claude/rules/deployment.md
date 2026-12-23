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

The root `.dockerignore` keeps `frontend-spa/`, `frontend-spa-react/`, `frontend-mfe/`, the compose files, `debezium/`, `target/`, `.git`, IDE
files etc. out of the context. **If you add a module, add its pom/src `COPY` lines to both Dockerfiles.**

Both services run with 3 replicas (`x-service-deploy`; chart: `services.replicas`), so they have **no `container_name`**:
address them by service name (`docker compose logs author-service`), containers are
`booksmanagement-microservices-author-service-<n>`. Traefik balances over the healthy ones. Anything scheduled or run at
start-up must tolerate several instances.

**Resource limits:** every container in both compose files has `deploy.resources.limits` (CPU + memory); a new container
needs them too. The memory limits equal the chart's (`resources` in `values.yaml`): change both. JVM heaps
(`JAVA_OPTS`, `KAFKA_HEAP_OPTS`, Connect's `HEAP_OPTS`) must fit into them. The chart sets no CPU limits.

## The three UIs

- `frontend-spa` (from `frontend-spa/Dockerfile`) is part of `docker-compose.yaml`, **behind** the API gateway (same
  origin as `/api`, no CORS): Traefik routes any path but `/api` to it.
- `frontend-spa-react` (from `frontend-spa-react/Dockerfile`, React + MUI) is in `docker-compose.yaml` the same way, on its
  own host name `${BM_REACT_HOST:-react.localhost}` (router priority 2, so the `/api` routers still win there): 
  http://react.localhost:4200. Keycloak gets its origin as `BM_REACT_ORIGIN` (realm placeholder); the chart's
  counterpart is `publicUrls.react` + Ingress `frontend-spa-react` with a host rule.
- The micro-frontends `shell`, `authors-mfe`, `publications-mfe` (from `frontend-mfe/Dockerfile`, one target each) are a
  **separate compose project**, `docker-compose.mfe.yaml` (`name: bm-mfe`), as if hosted elsewhere. They have their own
  Traefik `mfe-traefik` (`traefik:v3.6`, config `traefik/mfe/`: static `traefik.yml` + routes `routes.yml`, **file
  provider**, so no Docker API access and no labels; host port `${BM_MFE_HTTP_PORT:-4300}`, dashboard
  127.0.0.1:`${MFE_TRAEFIK_DASHBOARD_PORT:-8088}`). It routes `/mfe/<name>/` to the remotes (prefix stripped by
  `mfe-strip-prefix`) and any other path to the shell (priority 1), and adds security headers + gzip. They are on network
  `bm-mfe` only, with no route to the application's containers. The shell's nginx answers other `/mfe/...` paths with
  404. A remote that is down gets a 502 from Traefik. Either way the shell shows "not available". Start it after (or
  independently of) the application stack. `docker compose down` of one stack leaves the other running.
  **A new MFE container needs a router + service in `traefik/mfe/routes.yml`.**
- The MFE browser calls the APIs cross-origin at `BM_API_URL` (default `http://localhost:${BM_HTTP_PORT:-4200}/api`),
  which the shell container writes into `config.js` at start (the SPA's stays `/api`). In the SPA and shell images
  `docker/bm-config.py` is the `ENTRYPOINT`: it writes `config.js` from `BM_API_URL`/`BM_AUTH_URL`, then execs nginx's
  own `/docker-entrypoint.sh`, so those images carry `python3`. The application Traefik's `api-cors` middleware (on the
  `/api` routers) answers the preflight and allows only `${BM_MFE_ORIGIN:-http://localhost:4300}`. **A new request
  header or exposed response header the MFE uses must be added to that middleware** (and to the chart's).

## Traefik (API gateway)

`traefik:v3.6`, static config `traefik/traefik.yml`, routing via `traefik.*` container labels, published on
`${BM_HTTP_PORT:-4200}`: `/api/authors` + `/api/admin/authors` → author-service, `/api/books` + `/api/admin/books` →
publication-service, any other path on `react.localhost` → frontend-spa-react (priority 2), any other `/` → frontend-spa
(priority 1, keeps the `/api` routers ahead).
`author-service.localhost` / `publication-service.localhost` route a whole service (Swagger UI, actuator). The services
and both SPAs publish no host ports.

- `exposedByDefault=false`: **a new container needs `traefik.enable=true` + routers.**
- Traefik reads the Docker API through `socket-proxy` (read-only, `CONTAINERS`/`EVENTS` only, on an internal network), never the socket.
- Dashboard on 127.0.0.1:8080 (`/dashboard/`). The shared middlewares `security-headers@docker`/`compress@docker`/`api-cors@docker`
  are defined on the traefik container. `api-cors` allows the `Authorization` header. `security-headers` sends
  `X-Frame-Options: SAMEORIGIN` (not DENY: keycloak-js' silent SSO check frames the UI's `silent-check-sso.html`).
- Traefik skips containers whose Docker `HEALTHCHECK` is not healthy. Services run with `SERVER_FORWARD_HEADERS_STRATEGY=framework`.

## Networks (split by tier; a container joins only the networks it talks on)

`bm-edge` (traefik + frontend-spa + frontend-spa-react), `bm-backend` (traefik + both services, `internal`), `bm-author-data`/`bm-publication-data` (service + `postgres` +
`connect`, which reads both WALs), `bm-messaging` (kafka-1..3, connect, connect-init, kafka-ui, both services), `bm-identity` (keycloak, mailpit,
both services), `bm-keycloak-data` (keycloak + `postgres`, internal) and `socket-proxy`. Traefik is the only bridge between the SPAs and the
services: no UI container can reach the services, DBs, Kafka or Connect. The data and messaging networks aren't
`internal` because PostgreSQL, Kafka and Connect publish loopback ports for local tooling (Docker ignores published ports
on internal-only containers). `providers.docker.network` is `bm-edge`. Containers routed over another network need the
label `traefik.docker.network` (the services: `bm-backend`). That's why these networks have fixed `name:`s in compose.

## PostgreSQL

Compose runs **one server, `postgres`** (loopback port 5432, volume `postgres-data`), for everything that needs PostgreSQL. **Every
service keeps its own database with its own schemas**: `author_db` and `publication_db` (each `bm` + `bm_aud`, from its
Flyway migration), `keycloak` (own login, no access to the other two). Never let services share a database or schema.
- The inline config `postgres-init` creates databases and logins, on an empty volume only. A new service that needs
  PostgreSQL: add its database there, then `docker compose down -v` (or create it by hand).
- The chart does the same (`templates/postgres.yaml`, `postgres.databases`): a new database goes into both.
- The connectors' heartbeat (`pg_logical_emit_message`) is needed: replication slots are per database but the WAL is per
  server, so the slot of an idle database would hold back the WAL the others write.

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

## Observability (fluent-bit, lgtm)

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

The `Jenkinsfile` builds (`./mvnw package`, optionally `verify`) and builds the images of both compose files on the
agent. After an approval (`approvers`) it deploys to a staging server over ssh: it copies the compose files and what
they mount (`traefik/`, `keycloak/`, `debezium/`, `observability/`) to `deploy_dir`, transfers the `bm/*` images (`docker save | ssh …
docker load`; the others are pulled there) and runs `docker compose up -d --no-build` for the application, then for
`docker-compose.mfe.yaml` (`deploy_mfe`). There is no source tree or registry on the server.

Public URLs: compose takes `BM_PUBLIC_HOST` (default `localhost`). It sets Keycloak's `KC_HOSTNAME`, the issuer URI, the
UIs' API/Keycloak URLs, the CORS origin, and `BM_SPA_ORIGIN`/`BM_MFE_ORIGIN` on the keycloak container (`BM_REACT_ORIGIN` comes from `BM_REACT_HOST` instead) (the realm
file uses them as `${…:default}` placeholders in `bm-ui`'s redirect URIs and web origins, resolved by Keycloak on
import). `BM_PUBLIC_IP` is the bind address of the browser-facing ports 4200/4300/8180 (default `DOCKER_IP`). Jenkins
sets them to `public_host` (default the server) and `0.0.0.0`. The tooling ports (DBs, Kafka, Connect, Mailpit) stay on `DOCKER_IP`.
