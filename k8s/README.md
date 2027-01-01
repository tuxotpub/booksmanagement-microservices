# Books management on Kubernetes (kind)

The same stack as `../docker-compose.yaml`, as a Helm chart, run locally on [kind](https://kind.sigs.k8s.io/).
Docker compose stays the default way to run it; both can run **at the same time** (the kind ports are the compose
ports + 10000) and use the **same images** (`docker compose build` builds them, `kind load` copies them into the
cluster).

![Workloads in the kind cluster](../docs-images/arch_kubernetes.png)

```
k8s/
  kind/cluster.yaml          kind cluster: a control plane and two workers, NodePorts mapped to 127.0.0.1 (table below)
  kind/traefik-values.yaml   Traefik = API gateway (Gateway API), as in compose
  kind/tls-values.yaml, kind/traefik-tls-values.yaml   on top of the two charts' values for TLS=1 (HTTPS)
  kind/istio/, kind/check-mesh.py   Istio's values for MESH=1 (mutual TLS between the pods), and its check
  kind/headlamp-values.yaml  Headlamp = Kubernetes dashboard
  kind/metrics-server-values.yaml   metrics-server = CPU usage for the services' autoscaling
  kind/up.py, kind/down.py   create/update and delete everything
  helm/booksmanagement/      the application chart
  helm/booksmanagement.yaml  what Helm renders from it (generated)
  kubectl/up.py, kubectl/down.py   the same without Helm, with the rendered Traefik, metrics-server and Headlamp (kubectl/*.yaml)
  argocd/                    GitOps: Argo CD values, the app of apps (bootstrap/), one values file per pipeline (envs/)
```

## Run it

Needs Docker, [kind](https://kind.sigs.k8s.io/docs/user/quick-start/#installation),
[kubectl](https://kubernetes.io/docs/tasks/tools/) [Helm](https://helm.sh/docs/intro/install/) (3 or 4) and Python 3 (the scripts).

```bash
k8s/kind/up.py          # cluster + Gateway API CRDs + Traefik + metrics-server + Headlamp + build/load images + chart; re-run after a code change
k8s/kind/down.py        # delete the cluster (all data)
```

`up.py` is idempotent. `SKIP_BUILD=1` skips `docker compose build`, `HELM_ARGS="--set ..."` passes values to the
chart. The first run takes a while (node image, Keycloak, Kafka and Debezium images are pulled inside the cluster).
The images keep their `1.0` tag. `up.py` writes each image's id into the release (`imageIds`, a pod annotation),
so only rebuilt images roll their pods.

| What | kind | compose |
|---|---|---|
| APIs (Traefik) | http://localhost:14200/api | http://localhost:4200/api |
| micro-frontends | http://localhost:14300 | http://localhost:4300 |
| SPA | http://localhost:14400 | http://localhost:4400 |
| React SPA | http://localhost:14500 | http://localhost:4500 |
| Swagger UI | http://author-service.localhost:14200/swagger-ui.html | …:4200 |
| Keycloak (admin `admin`/`admin`) | http://localhost:18180 | http://localhost:8180 |
| Mailpit | http://localhost:18025 | http://localhost:8025 |
| Traefik dashboard | http://localhost:18080/dashboard/ | http://localhost:8080/dashboard/ |
| Kubernetes dashboard (Headlamp) | http://localhost:18090 | – |
| Grafana (logs, metrics, traces; `admin`/`admin`) | http://grafana.localhost:14200 | http://localhost:3000 |
| Kafka UI (Kafbat; optional, no login) | http://kafka-ui.localhost:14200 (`kafkaUi.enabled=true`) | http://localhost:8090 (`--profile kafka-ui`) |
| Docker dashboard (Portainer) | – | https://localhost:9443 (`--profile tools`) |

Same demo login as compose: `librarian@bm.local` / `librarian`.

Databases, Kafka and Connect have no host port; use port-forwards (pick free local ports while compose runs):

```bash
kubectl -n booksmanagement port-forward svc/postgres 15432:5432   # databases author_db, publication_db, keycloak
kubectl -n booksmanagement port-forward svc/connect 18083:8083     # curl localhost:18083/connectors
kubectl -n booksmanagement logs -f deploy/author-service
```

E2E tests against the cluster:
`./mvnw -Pe2e -pl e2e-tests verify -Dspring.profiles.active=kind`
(the micro-frontends: also `-De2e.base-url=http://localhost:14300`)

## Without Helm

```bash
k8s/kubectl/up.py       # same cluster, ports and resources, applied with kubectl; re-run after a code change
k8s/kubectl/down.py     # delete the cluster (all data)
```

Needs Docker, kind, kubectl and Python 3. `SKIP_BUILD=1` works as above, `KAFKA_UI=1` adds the Kafka UI.

- It applies generated files: `helm/booksmanagement.yaml` (the chart with its default values), `kubectl/traefik.yaml` and
  `kubectl/headlamp.yaml`. Don't edit them: change the chart or the values in `kind/`, then run the command in the file's
  header (only this needs Helm). `ci/check-charts.py` fails if the application's file is out of date; the other two are not checked.
- Only the default setup: `TLS`, `MESH`, `GITOPS`, `HELM_ARGS` and `BM_NAMESPACE` need `k8s/kind/up.py`.
- A cluster runs either the Helm releases or this: run `down.py` before switching.
- Unlike Helm, it doesn't delete resources that a newer version of the files no longer contains.

With either script: if `fluent-bit` keeps restarting with `Too many open files` (no logs, metrics or traces in Grafana), the host's
inotify limit is too low, typically with several kind clusters running: `sudo sysctl fs.inotify.max_user_instances=512`
(permanently: a file in `/etc/sysctl.d/`). The same limit can stop the
three-node cluster from being created at all (`could not find a log line that matches "Reached target ..."`).

## HTTPS

```bash
TLS=1 k8s/kind/up.py    # also with GITOPS=...; set it on every run, without it the stack goes back to HTTP
```

Same host ports, `https://` instead of `http://` for the APIs, the three UIs, Keycloak and the `*.localhost` hosts (Swagger UI,
Grafana, Kafka UI, Argo CD). First trust the local CA: [TLS](../technical-reference.md#tls).

- `up.py` creates the certificate and puts it into the Secret `bm-tls` in the namespaces `traefik` and `booksmanagement`.
  The Gateway's listener `web` switches to HTTPS; the UIs' nginx (443) and Keycloak (8443) speak TLS themselves behind the same node
  ports (chart value `tls.enabled`). Another certificate: put it into that Secret, valid for the hosts of `publicUrls`.
- **An existing cluster** keeps its old sign-in URLs, because Keycloak imports the realm on its first start only: delete the
  realm `booksmanagement` in the admin console and restart Keycloak (this deletes the users added since), or recreate the
  cluster. The same applies when going back to HTTP.
- Mailpit, the Traefik dashboard and Headlamp stay on HTTP. So does the traffic inside the cluster (services, databases,
  Kafka), unless you add the [mesh](#mutual-tls-inside-the-cluster-istio-ambient).
- With GitOps, the branch Argo CD follows must contain the TLS values files, and its UI images must be built from a commit
  that has the `include /etc/nginx/tls/*.conf` line.
- The E2E profile `kind` expects HTTP.

## Mutual TLS inside the cluster (Istio ambient)

```bash
MESH=1 k8s/kind/up.py           # combine with TLS=1 for the browser's side; set both on every run
k8s/kind/check-mesh.py          # after using the app for a minute: who talks to whom, encrypted or not
```

Istio encrypts all traffic between the pods with mutual TLS: Kafka, PostgreSQL, OTLP and logs to Grafana's backend, Kafka
Connect, Traefik → services, services → Keycloak. No application changes and no sidecars: one proxy per node (`ztunnel`) does it,
with certificates that Istio issues and renews.

- `up.py` installs Istio (namespace `istio-system`, values in `kind/istio/`) and labels the namespaces `traefik` and
  `booksmanagement` with `istio.io/dataplane-mode=ambient`. The chart value `mesh.enabled` adds the `PeerAuthentication`s
  (`STRICT`: plaintext is rejected) and Istio's port 15008 in the NetworkPolicies, and rolls the pods.
- **Not encrypted by the mesh:** what the browser reaches through a node port (the UIs, Keycloak, Mailpit; the first two have
  `TLS=1`), the kubelet's probes, and traffic to pods outside the two namespaces (DNS, the Kubernetes API has its own TLS).
- Switching on or off restarts the pods; expect a short outage. Without `MESH=1` the pods leave the mesh, and Istio stays
  installed but unused (`down.py` removes everything).

What to look at before using it for real:

| Question | How |
|---|---|
| Is everything encrypted? | `check-mesh.py` |
| Is plaintext really rejected? | Take the NetworkPolicies away, which would block the test first: `HELM_ARGS="--set networkPolicies.enabled=false" MESH=1 k8s/kind/up.py`, then `kubectl run plain -n default --rm -it --restart=Never --image=curlimages/curl:8.17.0 -- curl -m 5 http://author-service.booksmanagement:8081/actuator/health`. It must fail, and `check-mesh.py` shows it as rejected. Afterwards run `up.py` without `HELM_ARGS` |
| What does it cost? | Response times (Grafana) and memory of `istiod` and `ztunnel`, with and without `MESH=1`, under the same load |
| What if Istio fails? | `kubectl -n istio-system rollout restart ds/ztunnel` (open connections break: do Kafka, Debezium and the services recover?), or `scale deploy/istiod --replicas=0` (existing pods keep working until their certificates expire, new ones don't start properly) |

The pods are spread over two workers, so part of the traffic really crosses between nodes (though all on one machine). Known limits of this setup: all
pods share the ServiceAccount `default` and so one identity, and the NetworkPolicies can't tell ports apart inside the tunnel. A real
cluster would add a ServiceAccount per component and `AuthorizationPolicy`s.

## GitOps with Argo CD

The CI pipelines (`../.github/workflows/ci.yml`, `../.gitlab-ci.yml`) don't deploy themselves: on main they push
the images to their registry (`<registry>/<name>:<commit>`) and commit that tag into their environment's values file,
`argocd/envs/github.yaml` or `argocd/envs/gitlab.yaml` (`ci/gitops-deploy.py`). Argo CD in the cluster follows the
file and rolls out the change (polls every minute). The GitHub workflows are manual only for now (Actions > CI > Run
workflow), and their image publishing and deploy jobs are disabled: `GITOPS=github` gets no new images until they are
enabled again in `ci.yml`.

![From a commit to a running stack](../docs-images/arch_delivery.png)

```bash
k8s/kind/down.py                       # a cluster runs either the Helm releases or Argo CD
GITOPS=github k8s/kind/up.py           # or GITOPS=gitlab; GITOPS_REPO/GITOPS_BRANCH default to origin/main
# private images (GHCR packages start private): a token that may read packages / read_registry
GITOPS=github REGISTRY_USER=me REGISTRY_TOKEN=... k8s/kind/up.py
# private repository: GIT_TOKEN=... (GIT_USER)
```

`up.py` then installs the Gateway API's CRDs, Headlamp, Argo CD (`argocd/argocd-values.yaml`) and the root Application
`booksmanagement-root`, which renders `argocd/bootstrap` (app of apps) from Git:

| Application | Source | Namespace |
|---|---|---|
| `traefik` (sync wave -1) | Traefik chart 43.1.0 with `kind/traefik-values.yaml` | `traefik` |
| `booksmanagement` | `helm/booksmanagement` with `argocd/envs/<env>.yaml` | `booksmanagement` |

All sync automatically, prune and undo manual changes (selfHeal): change the cluster through Git. Argo CD's UI is on
http://argocd.localhost:14200 (through Traefik), user `admin`, password
`kubectl -n argocd get secret argocd-initial-admin-secret -o jsonpath='{.data.password}' | base64 -d`.

- Until the first pipeline run on main the environment's `images.tag` is empty: the pods can't pull.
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
  `docker compose --profile tools up -d portainer` (optional, not started by default). Create the admin user within 5 minutes of the first start (otherwise
  `docker restart portainer`). It mounts the Docker socket, which means root on the host, so it only listens on
  127.0.0.1.

## Observability of the services

The same as in compose: the services send traces and metrics to `fluent-bit`, which also tails their logs and passes everything
on to `lgtm`. Grafana: **Dashboards → Books management → services overview**.

- Chart: `templates/observability.yaml`, configuration shared with compose (`observability/`).
- `fluent-bit` is a DaemonSet: one pod per node, because it reads the services' log files there.
- Traefik sends its traces and metrics to `lgtm` directly (`kind/traefik-values.yaml`).
- Everything else (signals, settings, queries): [technical reference](../technical-reference.md#observability-of-the-services-opentelemetry).

## Observability of Kubernetes

Separate from the services' telemetry, the chart collects that of the cluster (`templates/kubernetes-monitoring.yaml`,
configuration and dashboard in `files/kubernetes-monitoring/`). Grafana: **Dashboards → Books management → Kubernetes**.

| Pod (OpenTelemetry Collector) | Collects | Rights |
|---|---|---|
| `otel-agent` (DaemonSet, also on the control plane) | from the kubelet: CPU, memory, network and file systems of the node, its pods and containers; the logs of all containers except the two services' (`fluent-bit` tails those) | ClusterRole: `nodes/stats`; reads the node's `/var/log` as root without capabilities |
| `otel-cluster` (Deployment, one pod) | from the Kubernetes API: node conditions, pod phases, restarts, requests and limits, replicas wanted and available; the events | ClusterRole: read-only, no Secrets or ConfigMaps |

- Both send to `lgtm` over OTLP. Loki: `{service_name="kubernetes-events"}`, `{k8s_namespace_name="kube-system"}`,
  `{service_name="kafka"}` (the container's name). Prometheus: `k8s_*` and `container_*`.
- It covers the whole cluster, not only the application's namespace. Off: `HELM_ARGS="--set observability.kubernetes.enabled=false" k8s/kind/up.py`.
- No traces of the control plane: the API server and the kubelet would need their own tracing configuration in `kind/cluster.yaml`.

## Autoscaling

Each service runs with 3 pods and grows up to 6 under load (`HorizontalPodAutoscaler`, values `services.autoscaling.*`;
no compose counterpart): when its pods use more than 300m CPU on average for a minute, pods are added; after five quiet minutes
they go again, one a minute. 6 is the limit because the Kafka topics have 6 partitions. The CPU usage comes from metrics-server
(namespace `kube-system`), which both `up.py` install; without it the services stay at 3 pods.

```bash
kubectl -n booksmanagement get hpa -w       # usage / target, current number of pods
kubectl -n booksmanagement top pods
```

The pods of a service are spread evenly over the nodes (`topologySpreadConstraints`: 2 + 1 on the two workers, 3 + 3 scaled out).
It is a preference: while a node is down they all start on the other one, and they don't move back by themselves afterwards
(`kubectl -n booksmanagement rollout restart deployment author-service publication-service` spreads them again).

Six more pods can take up to 4 GB of memory. Fixed number of pods: `HELM_ARGS="--set services.autoscaling.enabled=false" k8s/kind/up.py`.

## How the chart maps compose

| compose | chart |
|---|---|
| `postgres` | StatefulSet `postgres` with a volume; one database per service (`postgres.databases`: `author_db`, `publication_db`, `keycloak`), created by the ConfigMap `postgres-init` on the first start |
| `postgres-replica` (profile `replica`) | StatefulSet `postgres-replica` with its own volume, off by default: `HELM_ARGS="--set postgres.replica.enabled=true" k8s/kind/up.py`, which also sets the services' `DB_REPLICA_ENABLED`. An existing `postgres` volume lacks its login ([read replica](../technical-reference.md#read-replica)) |
| `kafka-1`, `kafka-2`, `kafka-3` | StatefulSet `kafka-broker` (KRaft, `kafka.replicas: 3`, the minimum; each pod broker and controller with its own volume, fixed `CLUSTER_ID`), headless Service `kafka-headless`, PodDisruptionBudget (one node at a time) |
| `connect` | Deployment (offsets/configs in Kafka topics) |
| `connect-init` | Job `connect-init-<revision>`. It waits for Connect and both services' readiness, then `PUT`s both outbox connectors (`author`, `publication`) |
| `kafka-ui` (profile `kafka-ui`) | Deployment + HTTPRoute `kafka-ui.localhost`, off by default: `HELM_ARGS="--set kafkaUi.enabled=true" k8s/kind/up.py` (Argo CD: `kafkaUi.enabled` in `argocd/envs/<env>.yaml`). No login, so only for a private gateway |
| `redis` | Deployment without a volume. `HELM_ARGS="--set redis.enabled=false" k8s/kind/up.py` leaves it out and switches the services' cache off (compose: `CACHE_TYPE=none`) |
| `keycloak`, `mailpit` | Deployments, NodePort Services (own origins, not behind the gateway, as in compose) |
| `author-service`, `publication-service` (3 replicas each) | Deployments with 3 to 6 pods each (`services.replicas`, `services.autoscaling`, [below](#autoscaling)), a PodDisruptionBudget each (one pod at a time); probes on `/actuator/health/liveness` and `/readiness`. Graceful shutdown: a 5s `preStop` sleep, then SIGTERM, `terminationGracePeriodSeconds: 45` (values `services.preStopSleepSeconds`/`terminationGracePeriodSeconds`). Both get `KAFKA_BOOTSTRAP_SERVERS` and the size of their database pool (`services.dbPool`) |
| `frontend-spa`, `frontend-spa-react`, `shell` | Deployments, NodePort Services (own origins, not behind the gateway, as in compose) |
| `authors-mfe`, `publications-mfe` | Deployments, ClusterIP Services: the shell's nginx proxies `/mfe/authors/`, `/mfe/publications/` to them |
| `traefik` + labels | Traefik from its own chart; its `Gateway` `traefik-gateway` (namespace `traefik`) + the chart's `HTTPRoute`s with Traefik `Middleware`s (`api-cors`, `security-headers`, `api-rate-limit` with `gateway.rateLimit`, `api-limit` with `gateway.maxInFlightRequests`, `compress`) as `ExtensionRef` filters |
| `socket-proxy` | not needed (Traefik reads the Kubernetes API) |
| `fluent-bit` | DaemonSet `fluent-bit` (`observability.fluentBit.*`) with the same configuration (symlink `files/fluent-bit` → `observability/fluent-bit/`) as ConfigMap; tails the services' files in the node's `/var/log/containers`, keeps its read positions in the node's `/var/lib/fluent-bit-<namespace>`. The services get `OTLP_ENDPOINT=http://fluent-bit:4318` and JSON logs. `observability.enabled=false` turns all of it off |
| `lgtm` (grafana/otel-lgtm) | StatefulSet `lgtm` with a volume (`observability.*`), HTTPRoute `grafana.localhost`, dashboards from `observability/grafana/` (symlink `files/grafana`) as ConfigMap `lgtm-dashboards`; the gateway Traefik exports to it (`kind/traefik-values.yaml`; `up.py` and the Argo CD bootstrap point it at `lgtm.<namespace>.svc`) |
| – (Kubernetes only) | DaemonSet `otel-agent` and Deployment `otel-cluster` (`observability.kubernetes.*`): metrics, logs and events of Kubernetes itself ([above](#observability-of-kubernetes)) |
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
- **The UIs are outside the gateway**, as in compose: Traefik serves the APIs, the service hosts and the tools. Their
  NodePorts (`nodePorts.mfe`/`.spa`/`.react`) are mapped to the host by `kind/cluster.yaml`.
- **Gateway API.** `up.py` installs its CRDs (no chart brings them; `GATEWAY_API_VERSION` in both `up.py`, the version that the
  Traefik version supports). Check: `kubectl get gateway,httproute -A`. Another gateway: `gateway.*` in `values.yaml`, but the
  CORS, header and compression filters are Traefik's own (`gateway.traefikMiddlewares`).
- **Upgrading from the Ingresses.** Re-run the same `up.py`, no new cluster needed; expect a short interruption of the APIs. Helm
  and Argo CD remove the old resources (Argo CD: re-run `up.py` with `GITOPS=<env>` first, it installs the CRDs). After
  `k8s/kubectl/up.py` they stay, unused:
  `kubectl -n booksmanagement delete ingress api service-hosts grafana kafka-ui --ignore-not-found; kubectl delete ingressclass traefik`.
- **Upgrading from the UIs behind Traefik** (release `traefik-mfe`). kind maps host ports only when it creates a cluster:
  recreate it (`k8s/kind/down.py`, then `k8s/kind/up.py`; deletes all its data).
- **Upgrading from the one-node cluster.** kind can't add nodes to an existing cluster, and `up.py` keeps using the one it finds:
  recreate it (`k8s/kind/down.py`, then `k8s/kind/up.py`; deletes all its data).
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
