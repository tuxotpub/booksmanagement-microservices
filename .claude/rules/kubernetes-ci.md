---
paths:
  - "k8s/**"
  - "ci/**"
  - ".github/**"
  - ".gitlab-ci.yml"
  - ".gitlab/**"
  - "Jenkinsfile.e2e"
  - "docker-compose.ci.yaml"
  - "certs/**"
---

# Kubernetes (kind + Helm), GitOps, CI pipelines

`k8s/` runs the same stack on a local kind cluster, next to compose (not instead of it): `k8s/helm/booksmanagement`
(the chart), `k8s/kind/` (cluster config, Traefik and Headlamp values, `up.py`/`down.py`). Details in `k8s/README.md`.
**A change to the compose stack usually needs the symmetric change in the chart** (env vars, images/versions, ports,
CORS headers, the realm's origins). Agent `deployment-parity-checker`.

## Chart and cluster

- Same images: `up.py` runs `docker compose build`, `kind load`s the `bm/*` images and passes their
  ids as the `imageIds` value (a pod annotation, so rebuilt images roll the pods; tags stay `1.0`).
- `kind/cluster.yaml`: a control plane (has all port mappings, runs no application pods) and two workers. kind can't change the nodes of
  an existing cluster: recreate it.
- kind host ports = compose ports + 10000 (API 14200, MFE 14300, SPA 14400, React SPA 14500, Keycloak 18180, Mailpit 18025, Traefik dashboard
  18080, Headlamp 18090), so both stacks can run at once. `publicUrls` in `values.yaml` must match `kind/cluster.yaml`. The
  chart passes `publicUrls.spa`/`.mfe`/`.react` to Keycloak as `BM_SPA_ORIGIN`/`BM_MFE_ORIGIN`/`BM_REACT_ORIGIN` (the realm's `bm-ui` origin placeholders, as in compose).
- `services.replicas` (3, at least 3, else the chart fails): pods of each service, with a PodDisruptionBudget each (one
  pod at a time), spread over the nodes (`topologySpreadConstraints`; keep `ScheduleAnyway`, else pods stay pending while a node is
  down). Compose: `x-service-deploy`.
- `services.autoscaling` (on, no compose counterpart, on purpose): a HorizontalPodAutoscaler per service, `services.replicas` to
  `maxReplicas` (6 = the topics' partitions). **The Deployment then has no `replicas`** (an upgrade or Argo CD would reset the number).
  `postgres.maxConnections` must cover the scaled-out pods. Needs metrics-server (`kind/metrics-server-values.yaml`, both `up.py`).
- Per-service values in `services.instances.<name>`: `kafka: true` (both: gets `KAFKA_BOOTSTRAP_SERVERS`, may reach
  Kafka), `env` (extra variables). `database` = its key in `postgres.databases`.
- PostgreSQL: one StatefulSet `postgres` with a volume, one database per service (`postgres.databases`, created by the
  ConfigMap `postgres-init` on an empty volume only; compose: the inline config `postgres-init`).
- Read replica: `templates/postgres-replica.yaml` (`postgres.replica.*`, off by default); enabling it also sets the services' `DB_REPLICA_*` and
  its NetworkPolicy rules (services → `postgres-replica` → `postgres`).
- The `connect-init` Job registers the connectors of `files/debezium` (symlinks to `debezium/`).
- Kafka: StatefulSet `kafka-broker` (`kafka.replicas`, at least 3, else the chart fails), pods addressed as
  `kafka-broker-<n>.kafka-headless` (helper `bm.kafkaBootstrap`), node id from the pod ordinal, static controller quorum.
- Kafka UI: `templates/kafka-ui.yaml` (`kafkaUi.*`, off by default, no login), HTTPRoute `kafka-ui.localhost`; its NetworkPolicy
  rules (gateway → `kafka-ui` → `kafka`, `connect`) exist only when enabled.
- Redis: `templates/redis.yaml` (`redis.*`, on by default); disabling it also sets the services' `CACHE_TYPE=none`.
- Fixed resource names (one release per namespace): `debezium/*.json` and the realm refer to `postgres`, `mailpit`, ….
  `files/` holds symlinks to `keycloak/realm-booksmanagement.json` and `debezium/*.json` (no copies). The chart
  substitutes the connectors' DB credentials.
- Traefik comes from its own chart (release `traefik`): the APIs, not the UIs. **Gateway API, no Ingress** (that provider is off): the
  Gateway `traefik-gateway` belongs to that release (`kind/traefik-values.yaml`), the chart's `HTTPRoute`s attach to it (`gateway.*`,
  helpers `bm.parentRefs`, `bm.backendRefs`, `bm.hostRoute`: they write out the API's defaults, else Argo CD shows drift). Its CRDs come
  from both `up.py` (`GATEWAY_API_VERSION`, tied to Traefik's version). Filters: Traefik `Middleware`s (`api-cors` etc., the counterpart of compose's labels: **a new CORS header goes into both**).
- The UIs are outside the gateway, as in compose: NodePort Services (`nodePorts.mfe`/`.spa`/`.react`), origins
  `publicUrls.*`. The remotes are ClusterIP Services that accept only the shell, whose nginx proxies `/mfe/<name>/` to
  their **fully qualified** names (`BM_AUTHORS_MFE_URL`, …: nginx ignores resolv.conf's search domains).
- `NetworkPolicy`s replace the tier networks: **a new component needs its allow rule in `templates/networkpolicies.yaml`.**
- Pods set `enableServiceLinks: false` (the Kafka/Debezium images turn `KAFKA_*`/`CONNECT_*` env vars into config).
  `connect-init` is a Job per release revision.
- Observability of the services: `templates/observability.yaml` (`observability.*`): DaemonSet + Service `fluent-bit` (ConfigMap from
  `files/fluent-bit` → `observability/fluent-bit/`, the same files as compose; tails `/var/log/containers` of the services,
  no API access), StatefulSet + Service `lgtm`, HTTPRoute `grafana.localhost`, ConfigMap `lgtm-dashboards` from
  `files/grafana` → `observability/grafana/`. NetworkPolicies: services → `fluent-bit` → `lgtm` ← gateway. Traefik
  exports to `lgtm.<namespace>.svc` (`kind/traefik-values.yaml` default; `up.py` and the bootstrap's
  `traefik` Application set it per namespace).
- Observability of Kubernetes: `templates/kubernetes-monitoring.yaml` (`observability.kubernetes.*`, no compose counterpart, on purpose):
  OpenTelemetry Collectors `otel-agent` (DaemonSet: kubelet metrics, logs of all containers but the services') and `otel-cluster` (one pod:
  object state, events) → `lgtm`. Configuration and dashboard: `files/kubernetes-monitoring/` (real files, not links; a dashboard in
  `observability/grafana/` would be empty in compose). The only pods with an API token: **keep their ClusterRoles read-only,
  without Secrets/ConfigMaps**.
- Dashboards: Headlamp for Kubernetes (the Kubernetes Dashboard project is archived), Portainer CE for Docker
  (compose profile `tools`).

## Without Helm (`k8s/kubectl/up.py`, `down.py`)

Same cluster and resources with kubectl only, default values only (no TLS, mesh, GitOps). It applies **generated** files:
`k8s/helm/booksmanagement.yaml`, `k8s/kubectl/traefik.yaml`, `metrics-server.yaml`, `headlamp.yaml` (regenerate with the command in the header).
- **A change to the chart or to a file it links to (`files/`: realm, connectors, Fluent Bit, Grafana) needs
  `k8s/helm/booksmanagement.yaml` regenerated**, else `ci/check-charts.py` fails.
- Traefik/metrics-server/Headlamp: a change to `kind/traefik-values.yaml`, `kind/metrics-server-values.yaml`, `kind/headlamp-values.yaml` or a chart version in `kind/up.py` needs
  their file regenerated too (nothing checks it); Traefik's version also in `TRAEFIK_VERSION` (CRDs) of `kubectl/up.py`.
- The `bm/*` images come from the manifest, no list to maintain. A cluster runs either script's stack.

## HTTPS (`TLS=1 k8s/kind/up.py`)

Off by default (`tls.enabled`), same node and host ports. **Compose counterpart: `docker-compose.tls.yaml`**, change both. `up.py` creates the
Secret `bm-tls` from `certs/create.py`; the chart only refers to it.
- Values: `kind/tls-values.yaml` (chart, `publicUrls` as https), `kind/traefik-tls-values.yaml` (HTTPS on the Gateway's listener `web`, so
  the `HTTPRoute`s need no change). The Argo CD bootstrap uses both files (`tls.enabled`).
- The UIs' nginx includes `/etc/nginx/tls/*.conf` (ConfigMap `frontend-tls`): **keep that line in all three nginx configs.**
- Keycloak: HTTPS 8443 for the browser, HTTP 8080 only for the services, management port on HTTP (probes).
- **A new `*.localhost` host needs its name in `NAMES` of `certs/create.py`** (no wildcard: browsers reject it).

## Mutual TLS between the pods (`MESH=1 k8s/kind/up.py`)

Off by default (`mesh.enabled`), for evaluation, no compose counterpart (on purpose). Istio ambient: `up.py` installs it
(`ISTIO_VERSION`; check its supported Kubernetes versions before a bump) and labels the namespaces, in GitOps mode too; the
chart has `templates/mesh.yaml` (`PeerAuthentication` STRICT).
- **A pod the browser reaches by node port needs its container port in `$browserPorts` of `mesh.yaml`** (and `BROWSER` in
  `kind/check-mesh.py`), else it is rejected.
- NetworkPolicies: traffic between pods arrives on 15008. Rules with named sources get it automatically; never add it to
  a rule open to anyone (`"*"`), because the tunnel reaches every port of the pod: write a second rule (as `keycloak-http`).
- Label and `mesh.enabled` belong together: one without the other blocks all traffic or leaves it plaintext.

## GitHub Actions / GitLab CI (GitOps)

`.github/workflows/ci.yml` and `.gitlab-ci.yml` do the same thing: **keep the two pipeline files in step.** Their logic
lives in `ci/*.py` (Python 3, stdlib only, shared). Intended difference: the GitHub workflows (`ci.yml`, `docs.yml`, `e2e.yml`)
are manual only for now (`workflow_dispatch`; their automatic triggers are commented out),
and `ci.yml` only tests: its jobs `images` and `deploy` are disabled (`if: false`).

- test: `./mvnw verify`, the frontends' (`frontend-spa`, `frontend-spa-react`, `frontend-mfe`) lint + `npm test` + build, `ci/check-charts.py` (lints the charts, renders them with
  every `k8s/argocd/envs/*.yaml` and checks that `k8s/helm/booksmanagement.yaml` is up to date).
- docs, only when documentation changes: `arc42/render.py check` (the document renders, `docs-images/` is up to date): the
  GitLab job `docs`; on GitHub a workflow of its own, `docs.yml`, because `ci.yml` ignores documentation changes.
- On main (GitLab: the default branch), `ci/publish-images.py` builds the compose images and pushes the `bm/*` ones as
  `<registry>/<name>:<12-char commit>` (GHCR `ghcr.io/<owner>/<repo>`, `$CI_REGISTRY_IMAGE`). Then `ci/gitops-deploy.py`
  writes `images.registry`/`images.tag` into `k8s/argocd/envs/github.yaml` or `gitlab.yaml` and pushes that commit
  (`[skip ci]`). It retries on a moved branch and never moves an environment back to a commit the deployed one contains.
  GitLab needs the CI/CD variable `GITOPS_TOKEN` (project access token, `write_repository`).
- Nightly E2E: `.github/workflows/e2e.yml`, `.gitlab/e2e.yml` and `Jenkinsfile.e2e` (also kept in step), independent of the pipelines above;
  logic in `ci/run-e2e.py`. GitLab includes its file in scheduled pipelines only (the schedule itself is a project setting):
  **a new job in `.gitlab-ci.yml` must extend `.not-scheduled` or `.default-branch`**, else it runs nightly too
  (`docs` has its own `rules` with the same exclusion, plus `changes`).
  Jenkins' agent is permanent: compose project `bm-e2e` (removed with its volumes) and image tag `e2e` (`BM_E2E_IMAGE_TAG`
  in `docker-compose.e2e.yaml`), so it never touches the `bm/*:1.0` images the `Jenkinsfile` deploys.

## Local GitLab + Nexus (`docker-compose.ci.yaml`, `ci/local/`)

Runs `.gitlab-ci.yml` on this machine. Own compose project `bm-ci`, tooling only: **no Helm counterpart**, loopback only.

- `ci/local/setup.py` starts and configures it over the REST APIs. `.gitlab-ci.yml` stays free of local special cases:
  GitLab's own registry is off, and the project variables `CI_REGISTRY*` point at Nexus (`nexus:5000/booksmanagement`).
- TLS ends at the Traefik container `proxy` (`ci/local/traefik*.yml`), the only one with host ports. On the network `bm-ci` it
  owns the names `gitlab`/`nexus`; the real containers are `gitlab-app`/`nexus-app` on `bm-ci-backend`. **Never put them on
  `bm-ci`**: the names would resolve to both.
- Who trusts the CA (`certs/create.py`) and how: runner = `tls-ca-file`, the deploy job's git = file variable
  `GIT_SSL_CAINFO`, Docker-in-Docker = `certs.d/nexus:5000/ca.crt`, mounted by `runner-config.toml` (a template). A registry name
  or port change goes into `setup.py`, `certs/create.py`, `traefik.yml` and the compose file.
- Jobs join the network `bm-ci`. Don't use `*.localhost` names there: curl and git resolve
  them to the job container itself.
- The runner is at most as new as GitLab (same minor): bump both image versions together.

## Argo CD

`GITOPS=<env> k8s/kind/up.py` installs Argo CD (chart `argo/argo-cd`, `k8s/argocd/argocd-values.yaml`, UI
`http://argocd.localhost:14200`) instead of the Helm releases, plus a root Application on `k8s/argocd/bootstrap` (app of
apps: AppProject + Applications `traefik` (sync wave -1) and `booksmanagement` (the chart
with `k8s/argocd/envs/<env>.yaml`), automated sync with prune and selfHeal).

- Chart values for it: `images.registry`/`images.tag` (an empty registry = the local `bm/*:1.0`, helper `bm.image`) and
  `imagePullSecrets` (`bm-registry`, created by `up.py` from `REGISTRY_USER`/`REGISTRY_TOKEN`).
- Argo CD renders with `helm template` (`.Release.Revision` is always 1), so `connect-init` is also an Argo CD `Sync` hook
  (`BeforeHookCreation`). **Don't rely on `lookup` or revision-based names in the chart.**
- A cluster runs either mode (`up.py` refuses to mix them).
