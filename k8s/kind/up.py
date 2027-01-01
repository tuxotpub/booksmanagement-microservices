#!/usr/bin/env python3
"""Runs the books management stack on a local kind cluster (idempotent: re-run it after a code change).
  1. creates the kind cluster (k8s/kind/cluster.yaml) unless it exists
  2. installs the Gateway API's CRDs, Traefik (the application's gateway), metrics-server (for the autoscaling) and
     Headlamp (Kubernetes dashboard) with Helm
  3. builds the images with docker compose (docker-compose.yaml, same images as the compose stack) and loads them into
     kind
  4. installs/upgrades the Helm chart k8s/helm/booksmanagement
GitOps mode (GITOPS=<env>) instead of 3-4: installs Argo CD and a root Application (k8s/argocd/bootstrap), which
deploys Traefik and the chart from the Git repository with k8s/argocd/envs/<env>.yaml, i.e. the images the
CI pipeline of that environment pushed (github: GHCR, gitlab: the GitLab registry). A cluster runs either mode:
run down.py before switching.
Needs docker, kind, kubectl, helm and Python 3 on the PATH.

Environment:
  KIND_CLUSTER   cluster name                         (default booksmanagement, as in cluster.yaml)
  BM_NAMESPACE   namespace of the application         (default booksmanagement)
  SKIP_BUILD=1   don't build the images, only load the existing ones
  HELM_ARGS      extra arguments for the application's helm upgrade, e.g. "--set networkPolicies.enabled=false"
  TLS=1          HTTPS for the UIs, the APIs, Keycloak and the *.localhost tools, on the same ports (certs/create.py; needs
                 openssl). Set it on every run: without it, the stack goes back to HTTP
  MESH=1         Istio ambient mesh: mutual TLS for all traffic between the pods (check: k8s/kind/check-mesh.py). Set it on
                 every run: without it, the pods leave the mesh (Istio itself stays installed)
  GITOPS         github | gitlab (k8s/argocd/envs/<env>.yaml): GitOps mode with Argo CD
  GITOPS_REPO    Git repository Argo CD follows   (default: git remote origin, as https)
  GITOPS_BRANCH  its branch                       (default main)
  GIT_TOKEN      read token for a private repository (+ GIT_USER, default git)
  REGISTRY_USER, REGISTRY_TOKEN  pull credentials for private images (secret bm-registry; REGISTRY_SERVER default
                 ghcr.io or registry.gitlab.com)
"""
import base64
import hashlib
import json
import os
import re
import shlex
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path


def env(name: str, default: str = "") -> str:
    """Like the shell's ${NAME:-default}: unset and empty both give the default."""
    return os.environ.get(name) or default


ROOT = Path(__file__).resolve().parent.parent.parent
KIND_DIR = ROOT / "k8s/kind"
CHART = ROOT / "k8s/helm/booksmanagement"
CLUSTER = env("KIND_CLUSTER", "booksmanagement")
NS = env("BM_NAMESPACE", "booksmanagement")
CONTEXT = f"kind-{CLUSTER}"
TLS = env("TLS") == "1"
SCHEME = "https" if TLS else "http"
TLS_SECRET = "bm-tls"  # also in the chart's values.yaml and traefik-tls-values.yaml
MESH = env("MESH") == "1"
ISTIO_VERSION = "1.32.2"  # supports Kubernetes 1.33 to 1.37
TRAEFIK_CHART_VERSION = "43.1.0"  # also in k8s/argocd/bootstrap/values.yaml
GATEWAY_API_VERSION = "v1.7.0"  # the one Traefik's version supports; also in k8s/kubectl/up.py
ARGOCD_CHART_VERSION = "10.20.12"
HEADLAMP_CHART_VERSION = "0.46.0"
METRICS_SERVER_CHART_VERSION = "3.14.0"

# compose service -> image (docker-compose.yaml builds them)
IMAGES = [
    "bm/author-service:1.0",
    "bm/publication-service:1.0",
    "bm/frontend-spa:1.0",
    "bm/frontend-spa-react:1.0",
    "bm/shell:1.0",
    "bm/authors-mfe:1.0",
    "bm/publications-mfe:1.0",
]
COMPOSE_SERVICES = ["author-service", "publication-service", "frontend-spa", "frontend-spa-react", "shell",
                    "authors-mfe", "publications-mfe"]


def fail(message: str) -> None:
    sys.exit(message)


def step(message: str) -> None:
    print(f"\n==> {message}", flush=True)


def run(*args, input: str | None = None, capture: bool = False, check: bool = True, quiet: bool = False,
        cwd: Path | None = None) -> subprocess.CompletedProcess:
    return subprocess.run([str(a) for a in args], input=input, text=True, check=check, cwd=cwd,
                          stdout=subprocess.PIPE if capture else (subprocess.DEVNULL if quiet else None),
                          stderr=subprocess.DEVNULL if quiet else None)


def k(*args, **kwargs) -> subprocess.CompletedProcess:
    return run("kubectl", "--context", CONTEXT, *args, **kwargs)


def h(*args, **kwargs) -> subprocess.CompletedProcess:
    return run("helm", "--kube-context", CONTEXT, *args, **kwargs)


def k_apply_dry_run(*create_args: str, label: str | None = None) -> None:
    """kubectl create ... --dry-run=client -o yaml [| kubectl label --local ...] | kubectl apply -f -"""
    manifest = k(*create_args, "--dry-run=client", "-o", "yaml", capture=True).stdout
    if label:
        manifest = k("label", "--local", "-f", "-", label, "-o", "yaml", input=manifest, capture=True).stdout
    k("apply", "-f", "-", input=manifest)


def tls_secrets() -> str:
    """Creates the certificate (certs/create.py) and its Secrets for Traefik and the application. Returns the checksum
    that rolls the pods after a renewal."""
    step(f"TLS certificate (Secret {TLS_SECRET})")
    run(sys.executable, ROOT / "certs/create.py")
    data = {name: (ROOT / "certs/generated" / name).read_bytes() for name in ("tls.crt", "tls.key")}
    for namespace in ("traefik", NS):
        k_apply_dry_run("create", "namespace", namespace)
        k("apply", "-f", "-", input=json.dumps({
            "apiVersion": "v1", "kind": "Secret", "type": "kubernetes.io/tls",
            "metadata": {"name": TLS_SECRET, "namespace": namespace},
            "data": {name: base64.b64encode(content).decode() for name, content in data.items()}}))
    return hashlib.sha256(data["tls.crt"]).hexdigest()


def mesh() -> None:
    """MESH=1: installs Istio in ambient mode and puts Traefik's and the application's namespace into the mesh. Else takes
    them out of it (the chart then closes the mesh's port)."""
    namespaces = ("traefik", NS)
    if not MESH:
        for namespace in namespaces:
            k("label", "namespace", namespace, "istio.io/dataplane-mode-", check=False, quiet=True)
        return
    step(f"Istio {ISTIO_VERSION} (ambient mode)")
    run("helm", "repo", "add", "istio", "https://blob.istio.io/istio-release/charts", "--force-update", capture=True)
    run("helm", "repo", "update", "istio", capture=True)
    # order: CRDs, control plane, node agent, node proxy
    for release, chart, values in (("istio-base", "base", None), ("istiod", "istiod", "istiod-values.yaml"),
                                   ("istio-cni", "cni", "cni-values.yaml"), ("ztunnel", "ztunnel", "ztunnel-values.yaml")):
        h("upgrade", "--install", release, f"istio/{chart}", "--version", ISTIO_VERSION, "-n", "istio-system",
          "--create-namespace", *(["-f", KIND_DIR / "istio" / values] if values else []), "--wait", "--timeout", "5m")
    for namespace in namespaces:
        k_apply_dry_run("create", "namespace", namespace)
        k("label", "namespace", namespace, "istio.io/dataplane-mode=ambient", "--overwrite")


def gateway_api() -> None:
    """The CRDs of the Gateway API, which no chart brings: Traefik, the application's and Argo CD's HTTPRoutes need them."""
    step(f"Gateway API {GATEWAY_API_VERSION} (CRDs)")
    k("apply", "--server-side", "--force-conflicts", "-f", "https://github.com/kubernetes-sigs/gateway-api/releases/download/"
      f"{GATEWAY_API_VERSION}/standard-install.yaml")
    k("wait", "--for=condition=Established", "--timeout=60s", "crd/gatewayclasses.gateway.networking.k8s.io",
      "crd/gateways.gateway.networking.k8s.io", "crd/httproutes.gateway.networking.k8s.io")


def install_headlamp() -> None:
    step("Headlamp (Kubernetes dashboard)")
    h("upgrade", "--install", "headlamp", "headlamp/headlamp", "--version", HEADLAMP_CHART_VERSION,
      "-n", "headlamp", "--create-namespace", "-f", KIND_DIR / "headlamp-values.yaml")


def install_metrics_server() -> None:
    step("metrics-server (CPU usage for the services' autoscaling)")
    h("upgrade", "--install", "metrics-server", "metrics-server/metrics-server", "--version", METRICS_SERVER_CHART_VERSION,
      "-n", "kube-system", "-f", KIND_DIR / "metrics-server-values.yaml")


def gitops(env_name: str, tls_checksum: str) -> None:
    """GitOps mode: metrics-server, Headlamp, Argo CD, credentials, then the root Application (k8s/argocd/bootstrap); Argo CD deploys
    the rest from Git."""
    repo = env("GITOPS_REPO") or run("git", "-C", ROOT, "remote", "get-url", "origin", capture=True).stdout.strip()
    # an ssh remote -> https (Argo CD has no ssh key)
    if m := re.fullmatch(r"git@([^:]+):(.*)", repo):
        repo = f"https://{m.group(1)}/{m.group(2)}"
    branch = env("GITOPS_BRANCH", "main")

    install_metrics_server()
    install_headlamp()

    step("Argo CD")
    h("upgrade", "--install", "argocd", "argo/argo-cd", "--version", ARGOCD_CHART_VERSION,
      "-n", "argocd", "--create-namespace", "-f", ROOT / "k8s/argocd/argocd-values.yaml", "--wait", "--timeout", "10m")

    if git_token := env("GIT_TOKEN"):
        step(f"Repository credentials ({repo})")
        k_apply_dry_run("-n", "argocd", "create", "secret", "generic", "booksmanagement-repo",
                        "--from-literal=type=git", f"--from-literal=url={repo}",
                        f"--from-literal=username={env('GIT_USER', 'git')}", f"--from-literal=password={git_token}",
                        label="argocd.argoproj.io/secret-type=repository")
    if registry_token := env("REGISTRY_TOKEN"):
        server = env("REGISTRY_SERVER", "registry.gitlab.com" if env_name == "gitlab" else "ghcr.io")
        registry_user = env("REGISTRY_USER") or fail("REGISTRY_USER: parameter null or not set")
        step(f"Registry credentials ({server}, secret bm-registry)")
        k_apply_dry_run("create", "namespace", NS)
        k_apply_dry_run("-n", NS, "create", "secret", "docker-registry", "bm-registry", f"--docker-server={server}",
                        f"--docker-username={registry_user}", f"--docker-password={registry_token}")

    step(f"Root Application ({repo} {branch}, env {env_name})")
    k("apply", "-f", "-", input=f"""\
apiVersion: argoproj.io/v1alpha1
kind: Application
metadata:
  name: booksmanagement-root
  namespace: argocd
spec:
  project: default
  source:
    repoURL: {repo}
    targetRevision: {branch}
    path: k8s/argocd/bootstrap
    helm:
      valuesObject:
        repoURL: {repo}
        targetRevision: {branch}
        env: {env_name}
        namespace: {NS}
        tls: {{enabled: {str(TLS).lower()}, checksum: "{tls_checksum}"}}
        mesh: {{enabled: {str(MESH).lower()}}}
  destination:
    server: https://kubernetes.default.svc
    namespace: argocd
  syncPolicy:
    automated: {{prune: true, selfHeal: true}}
""")

    print(f"""
Argo CD deploys the stack from {repo} ({branch}, k8s/argocd/envs/{env_name}.yaml); the first sync takes several minutes.
  Argo CD                 {SCHEME}://argocd.localhost:14200 (once Traefik runs), user admin, password:
                          kubectl --context {CONTEXT} -n argocd get secret argocd-initial-admin-secret -o jsonpath='{{.data.password}}' | base64 -d
  micro-frontends         {SCHEME}://localhost:14300
  SPA                     {SCHEME}://localhost:14400
  React SPA               {SCHEME}://localhost:14500
  APIs (Traefik)          {SCHEME}://localhost:14200/api
  Keycloak                {SCHEME}://localhost:18180        demo login: librarian@bm.local / librarian
  Mailpit                 http://localhost:18025
  Traefik dashboard       http://localhost:18080/dashboard/
  Grafana                 {SCHEME}://grafana.localhost:14200 (logs, metrics, traces), admin / admin
  Headlamp (k8s UI)       http://localhost:18090        token: kubectl --context {CONTEXT} create token headlamp -n headlamp""")


def traefik_otlp_endpoints() -> list[str]:
    """--set arguments: Traefik exports its spans and metrics to the chart's lgtm in the application's namespace
    (traefik-values.yaml has the default namespace booksmanagement)."""
    otlp = f"http://lgtm.{NS}.svc.cluster.local:4318"
    return ["--set", f"tracing.otlp.http.endpoint={otlp}/v1/traces",
            "--set", f"metrics.otlp.http.endpoint={otlp}/v1/metrics"]


def main() -> None:
    for tool in ("docker", "kind", "kubectl", "helm"):
        if shutil.which(tool) is None:
            fail(f"missing: {tool}")

    step(f"kind cluster {CLUSTER}")
    clusters = subprocess.run(["kind", "get", "clusters"], capture_output=True, text=True).stdout.splitlines()
    if CLUSTER in clusters:
        print("exists")
    else:
        run("kind", "create", "cluster", "--name", CLUSTER, "--config", KIND_DIR / "cluster.yaml")

    step("Helm repositories")
    run("helm", "repo", "add", "traefik", "https://traefik.github.io/charts", "--force-update", capture=True)
    run("helm", "repo", "add", "headlamp", "https://kubernetes-sigs.github.io/headlamp/", "--force-update",
        capture=True)
    run("helm", "repo", "add", "argo", "https://argoproj.github.io/argo-helm", "--force-update", capture=True)
    run("helm", "repo", "add", "metrics-server", "https://kubernetes-sigs.github.io/metrics-server/", "--force-update",
        capture=True)
    run("helm", "repo", "update", "traefik", "headlamp", "argo", "metrics-server", capture=True)

    # A cluster runs one mode: the Helm releases below or Argo CD (GitOps); both would fight over the same resources.
    if gitops_env := env("GITOPS"):
        if h("status", "booksmanagement", "-n", NS, check=False, quiet=True).returncode == 0:
            fail("The cluster runs the Helm releases of up.py: run k8s/kind/down.py first (deletes the data).")
        if not (ROOT / f"k8s/argocd/envs/{gitops_env}.yaml").is_file():
            fail(f"no k8s/argocd/envs/{gitops_env}.yaml")
        gateway_api()
        mesh()
        gitops(gitops_env, tls_secrets() if TLS else "")
        return
    if k("get", "application", "booksmanagement-root", "-n", "argocd", check=False, quiet=True).returncode == 0:
        fail("The cluster is managed by Argo CD: run k8s/kind/down.py first, or up.py with GITOPS=<env>.")

    tls_checksum = tls_secrets() if TLS else ""

    gateway_api()

    mesh()

    step("Traefik (API gateway)")
    h("upgrade", "--install", "traefik", "traefik/traefik", "--version", TRAEFIK_CHART_VERSION,
      "-n", "traefik", "--create-namespace", "-f", KIND_DIR / "traefik-values.yaml",
      *(["-f", KIND_DIR / "traefik-tls-values.yaml"] if TLS else []), *traefik_otlp_endpoints(),
      "--wait", "--timeout", "5m")

    install_metrics_server()
    install_headlamp()

    if env("SKIP_BUILD") != "1":
        step("Building the images (docker compose build)")
        run("docker", "compose", "build", *COMPOSE_SERVICES, cwd=ROOT)

    step("Loading the images into kind")
    # The tags stay the same across builds: the image ids go into the release as pod annotations, so a rebuilt image
    # rolls its pods and an unchanged one doesn't.
    with tempfile.NamedTemporaryFile("w", suffix=".yaml", prefix="bm-image-ids-") as ids_file:
        ids_file.write("imageIds:\n")
        for image in IMAGES:
            image_id = run("docker", "image", "inspect", "-f", "{{.Id}}", image, capture=True).stdout.strip()
            run("kind", "load", "docker-image", "--name", CLUSTER, image)
            ids_file.write(f'  "{image}": "{image_id}"\n')
        ids_file.flush()

        step(f"booksmanagement chart (namespace {NS})")
        # HELM_ARGS is a list of arguments
        h("upgrade", "--install", "booksmanagement", CHART, "-n", NS, "--create-namespace", "-f", ids_file.name,
          *(["-f", KIND_DIR / "tls-values.yaml", "--set-string", f"tls.checksum={tls_checksum}"] if TLS else []),
          *(["--set", "mesh.enabled=true"] if MESH else []),
          *shlex.split(env("HELM_ARGS")))

    step("Waiting for the application")
    rollout = subprocess.run(["kubectl", "--context", CONTEXT, "-n", NS, "rollout", "status", "deploy/author-service",
                              "deploy/publication-service", "deploy/keycloak", "--timeout", "10m"],
                             stderr=subprocess.DEVNULL)
    if rollout.returncode != 0:
        k("-n", NS, "get", "pods")

    print(f"""
Books management on kind ({CONTEXT}, namespace {NS}):
  micro-frontends         {SCHEME}://localhost:14300
  SPA                     {SCHEME}://localhost:14400
  React SPA               {SCHEME}://localhost:14500
  APIs (Traefik)          {SCHEME}://localhost:14200/api    Swagger UI: {SCHEME}://author-service.localhost:14200/swagger-ui.html
  Keycloak                {SCHEME}://localhost:18180        demo login: librarian@bm.local / librarian
  Mailpit                 http://localhost:18025
  Traefik dashboard       http://localhost:18080/dashboard/
  Grafana                 {SCHEME}://grafana.localhost:14200 (logs, metrics, traces), admin / admin
  Headlamp (k8s UI)       http://localhost:18090        token: kubectl --context {CONTEXT} create token headlamp -n headlamp""")


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as e:
        sys.exit(e.returncode)
