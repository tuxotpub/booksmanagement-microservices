# Books management on Kubernetes (kind)

The same stack as `../docker-compose.yaml` and `../docker-compose.mfe.yaml`, as a Helm chart, run locally on [kind](https://kind.sigs.k8s.io/).
Docker compose stays the default way to run it; both can run **at the same time** (the kind ports are the compose
ports + 10000) and use the **same images** (`docker compose build` builds them, `kind load` copies them into the
cluster).

```
k8s/
  kind/cluster.yaml          kind cluster: one node, NodePorts mapped to 127.0.0.1 (table below)
  kind/traefik-values.yaml   Traefik = ingress controller (API gateway), as in compose
  kind/traefik-mfe-values.yaml  the micro-frontends' own Traefik (second release), as docker-compose.mfe.yaml
  kind/headlamp-values.yaml  Headlamp = Kubernetes dashboard
  kind/up.py, kind/down.py   create/update and delete everything
  helm/booksmanagement/      the application chart
  argocd/                    GitOps: Argo CD values, the app of apps (bootstrap/), one values file per pipeline (envs/)
```

## Run it

Needs Docker, [kind](https://kind.sigs.k8s.io/docs/user/quick-start/#installation),
[kubectl](https://kubernetes.io/docs/tasks/tools/) [Helm](https://helm.sh/docs/intro/install/) (3 or 4) and Python 3 (the scripts).

```bash
k8s/kind/up.py          # cluster + both Traefiks + Headlamp + build/load images + chart; re-run after a code change
k8s/kind/down.py        # delete the cluster (all data)
```

`up.py` is idempotent. `SKIP_BUILD=1` skips `docker compose build`, `HELM_ARGS="--set ..."` passes values to the
chart. The first run takes a while (node image, Keycloak, Kafka and Debezium images are pulled inside the cluster).
The images keep their `1.0` tag. `up.py` writes each image's id into the release (`imageIds`, a pod annotation),
so only rebuilt images roll their pods.

| What | kind | compose |
|---|---|---|
| SPA + `/api` (Traefik) | http://localhost:14200 | http://localhost:4200 |
| React SPA (same Traefik) | http://react.localhost:14200 | http://react.localhost:4200 |
| micro-frontends (own Traefik) | http://localhost:14300 | http://localhost:4300 (`docker-compose.mfe.yaml`) |
| Swagger UI | http://author-service.localhost:14200/swagger-ui.html | …:4200 |
| Keycloak (admin `admin`/`admin`) | http://localhost:18180 | http://localhost:8180 |
| Mailpit | http://localhost:18025 | http://localhost:8025 |
| Traefik dashboard | http://localhost:18080/dashboard/ | http://localhost:8080/dashboard/ |
| Kubernetes dashboard (Headlamp) | http://localhost:18090 | – |
| Grafana (logs, metrics, traces; `admin`/`admin`) | http://grafana.localhost:14200 | http://localhost:3000 |
| Kafka UI (Kafbat; optional, no login) | http://kafka-ui.localhost:14200 (`kafkaUi.enabled=true`) | http://localhost:8090 (`--profile kafka-ui`) |
| Docker dashboard (Portainer) | – | https://localhost:9443 (`docker-compose.tools.yaml`) |

Same demo login as compose: `librarian@bm.local` / `librarian`.

Databases, Kafka and Connect have no host port; use port-forwards (pick free local ports while compose runs):

```bash
kubectl -n booksmanagement port-forward svc/postgres 15432:5432   # databases author_db, publication_db, keycloak
kubectl -n booksmanagement port-forward svc/connect 18083:8083     # curl localhost:18083/connectors
kubectl -n booksmanagement logs -f deploy/author-service
```

E2E tests against the cluster:
`./mvnw -Pe2e -pl e2e-tests verify -De2e.base-url=http://localhost:14200 -De2e.api-url=http://localhost:14200/api -De2e.auth-url=http://localhost:18180`
(the micro-frontends: `-De2e.base-url=http://localhost:14300`)

## GitOps with Argo CD

The CI pipelines (`../.github/workflows/ci.yml`, `../.gitlab-ci.yml`) don't deploy themselves: on master they push
the images to their registry (`<registry>/<name>:<commit>`) and commit that tag into their environment's values file,
`argocd/envs/github.yaml` or `argocd/envs/gitlab.yaml` (`ci/gitops-deploy.py`). Argo CD in the cluster follows the
file and rolls out the change (polls every minute).

```bash
k8s/kind/down.py                       # a cluster runs either the Helm releases or Argo CD
GITOPS=github k8s/kind/up.py           # or GITOPS=gitlab; GITOPS_REPO/GITOPS_BRANCH default to origin/master
# private images (GHCR packages start private): a token that may read packages / read_registry
GITOPS=github REGISTRY_USER=me REGISTRY_TOKEN=... k8s/kind/up.py
# private repository: GIT_TOKEN=... (GIT_USER)
```

`up.py` then installs Headlamp, Argo CD (`argocd/argocd-values.yaml`) and the root Application
`booksmanagement-root`, which renders `argocd/bootstrap` (app of apps) from Git:

| Application | Source | Namespace |
|---|---|---|
| `traefik`, `traefik-mfe` (sync wave -1) | Traefik chart 43.1.0 with `kind/traefik-values.yaml` / `kind/traefik-mfe-values.yaml` (`traefik-mfe`: `skipCrds`) | `traefik`, `traefik-mfe` |
| `booksmanagement` | `helm/booksmanagement` with `argocd/envs/<env>.yaml` | `booksmanagement` |

All sync automatically, prune and undo manual changes (selfHeal): change the cluster through Git. Argo CD's UI is on
http://argocd.localhost:14200 (through the application's Traefik), user `admin`, password
`kubectl -n argocd get secret argocd-initial-admin-secret -o jsonpath='{.data.password}' | base64 -d`.

- Until the first pipeline run on master the environment's `images.tag` is empty: the pods can't pull.
- The chart's values for it: `images.registry`/`images.tag` (empty registry: the local `bm/*:1.0` images) and
  `imagePullSecrets` (secret `bm-registry`, from `REGISTRY_USER`/`REGISTRY_TOKEN`).
- Argo CD renders the chart with `helm template`: `connect-init` runs as a sync hook (recreated on every sync).
- The secrets (passwords) are still the dev defaults of `values.yaml`, in Git: fine for a local cluster only (a real
  environment would use Sealed Secrets or External Secrets).
- GitHub: an approval step = protection rules on the environment `kind-github`; GitLab: the CI/CD variable
  `GITOPS_TOKEN` (project access token, `write_repository`) is required, approval = a protected environment
  `kind-gitlab`.

## Dashboards

- **Headlamp** (http://localhost:18090) is the Kubernetes web UI. The old Kubernetes Dashboard project is
  archived, and SIG UI recommends Headlamp in its place. Sign in with a token:
  `kubectl --context kind-booksmanagement create token headlamp -n headlamp`. Its service account is
  cluster-admin, which is acceptable only for a local cluster.
- **Portainer CE** (https://localhost:9443) is the Docker alternative to Docker Desktop's UI. It shows containers,
  logs, consoles, images, volumes and compose stacks.
  `docker compose -f docker-compose.tools.yaml up -d`. It is a separate compose project (`bm-tools`), so it is
  independent of the application stack. Create the admin user within 5 minutes of the first start (otherwise
  `docker restart portainer`). It mounts the Docker socket, which means root on the host, so it only listens on
  127.0.0.1.

## How the chart maps compose

| compose | chart |
|---|---|
| `postgres` | StatefulSet `postgres` with a volume; one database per service (`postgres.databases`: `author_db`, `publication_db`, `keycloak`), created by the ConfigMap `postgres-init` on the first start |
| `kafka-1`, `kafka-2`, `kafka-3` | StatefulSet `kafka-broker` (KRaft, `kafka.replicas: 3`, the minimum; each pod broker and controller with its own volume, fixed `CLUSTER_ID`), headless Service `kafka-headless`, PodDisruptionBudget (one node at a time) |
| `connect` | Deployment (offsets/configs in Kafka topics) |
| `connect-init` | Job `connect-init-<revision>`. It waits for Connect and both services' readiness, then `PUT`s both outbox connectors (`author`, `publication`) |
| `kafka-ui` (profile `kafka-ui`) | Deployment + Ingress `kafka-ui.localhost`, off by default: `HELM_ARGS="--set kafkaUi.enabled=true" k8s/kind/up.py` (Argo CD: `kafkaUi.enabled` in `argocd/envs/<env>.yaml`). No login, so only for a private ingress |
| `keycloak`, `mailpit` | Deployments, NodePort Services (own origins, not behind the ingress, as in compose) |
| `author-service`, `publication-service` (3 replicas each) | Deployments (`services.replicas: 3`, the minimum), a PodDisruptionBudget each (one pod at a time); probes on `/actuator/health/liveness` and `/readiness`. Graceful shutdown: a 5s `preStop` sleep, then SIGTERM, `terminationGracePeriodSeconds: 45` (values `services.preStopSleepSeconds`/`terminationGracePeriodSeconds`). Both get `KAFKA_BOOTSTRAP_SERVERS` |
| `frontend-spa` | Deployment, behind the ingress (`/`) |
| `frontend-spa-react` | Deployment, behind the same ingress controller on its own host name (host of `publicUrls.react`) |
| `shell`, `authors-mfe`, `publications-mfe` (`docker-compose.mfe.yaml`) | Deployments behind the MFE's own ingress controller (`/`, `/mfe/authors/`, `/mfe/publications/`) |
| `mfe-traefik` | a second Traefik release `traefik-mfe` (namespace `traefik-mfe`, `kind/traefik-mfe-values.yaml`, ingress class `traefik-mfe`, NodePort 30300) |
| `traefik` + labels | Traefik from its own chart; `Ingress` resources + Traefik `Middleware`s (`api-cors`, `security-headers`, `compress`, `mfe-strip-prefix`) |
| `socket-proxy` | not needed (Traefik reads the Kubernetes API) |
| `fluent-bit` | DaemonSet `fluent-bit` (`observability.fluentBit.*`) with the same configuration (symlink `files/fluent-bit` → `observability/fluent-bit/`) as ConfigMap; tails the services' files in the node's `/var/log/containers`, keeps its read positions in the node's `/var/lib/fluent-bit-<namespace>`. The services get `OTLP_ENDPOINT=http://fluent-bit:4318` and JSON logs. `observability.enabled=false` turns all of it off |
| `lgtm` (grafana/otel-lgtm) | StatefulSet `lgtm` with a volume (`observability.*`), Ingress `grafana.localhost`, dashboards from `observability/grafana/` (symlink `files/grafana`) as ConfigMap `lgtm-dashboards`; the ingress Traefik exports to it (`kind/traefik-values.yaml`; `up.py` and the Argo CD bootstrap point it at `lgtm.<namespace>.svc`) |
| tier networks | `NetworkPolicy`s (`networkPolicies.enabled`): default deny ingress plus one allow rule per component. kind's CNI enforces them |

Notes:

- **One release per namespace.** Resources have fixed names (`postgres`, `kafka-headless`, `keycloak`, `mailpit`, …)
  because `debezium/*.json` and the realm (SMTP host) use those host names.
- **Single source of truth.** `files/realm-booksmanagement.json` and `files/debezium/*.json` are symlinks to
  `keycloak/` and `debezium/`. Helm follows them and logs one INFO line per link. The chart replaces the
  connectors' database user and password with `postgres.username`/`.password`.
- **URLs.** `publicUrls` (browser origins) drives `KC_HOSTNAME`, the services' issuer URI, the CORS
  origin, the UIs' `config.js` and the realm's `bm-ui` origins (redirect URIs, web origins, post-logout URIs:
  placeholders in the realm file, filled from Keycloak's `BM_SPA_ORIGIN`/`BM_MFE_ORIGIN`/`BM_REACT_ORIGIN`, as in compose). Keycloak
  imports the realm on its **first** start only: after changing an origin, delete the realm in the admin console and restart Keycloak.
- **Two ingress controllers.** `traefik` serves the Ingresses of class `traefik` (both SPAs, APIs, service hosts),
  `traefik-mfe` those of class `traefik-mfe` (`ingress.mfeClassName`: shell and remotes). Both IngressClasses name
  the same controller, so each release filters by its own class (`providers.kubernetesIngress.ingressClass`). The
  remotes need the `mfe-strip-prefix` middleware (`ingress.traefikMiddlewares`). The MFE's dashboard isn't mapped to
  the host: `kubectl -n traefik-mfe port-forward deploy/traefik-mfe 18088:8080`.
- **Upgrading from one PostgreSQL per database.** The StatefulSets `author-db`, `publication-db` and `keycloak-db` are replaced
  by `postgres` with a new, empty volume; no data is carried over, and Kafka still holds Debezium's offsets of the old
  databases. Recreate the cluster: `k8s/kind/down.py`, then `k8s/kind/up.py` (deletes all its data).
- **Upgrading from the single-node Kafka.** The StatefulSet `kafka` is replaced by `kafka-broker` with new, empty volumes:
  let the outboxes and consumers drain first, records not yet consumed are not carried over. The old volume stays until
  you delete it (`kubectl -n booksmanagement delete pvc data-kafka-0`).
- **Pods** run with `enableServiceLinks: false`. Otherwise Kubernetes adds `KAFKA_PORT`/`CONNECT_*` variables
  that the Kafka and Debezium images would turn into broker or worker properties.
- **Secrets** (DB passwords, Keycloak admin) come from `values.yaml`. The defaults
  are the compose dev defaults.
