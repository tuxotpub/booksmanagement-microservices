#!/usr/bin/env python3
"""Runs the books management stack on a local kind cluster (idempotent: re-run it after a code change).
  1. creates the kind cluster (k8s/kind/cluster.yaml) unless it exists
  2. installs Traefik (the application's ingress controller) and Headlamp (Kubernetes dashboard) with Helm
  3. builds the images with docker compose (docker-compose.yaml + docker-compose.mfe.yaml, same images as the
     compose stacks) and loads them into kind
  4. installs/upgrades the Helm chart k8s/helm/booksmanagement
  5. installs the micro-frontends' own Traefik (release traefik-mfe)
GitOps mode (GITOPS=<env>) instead of 3-5: installs Argo CD and a root Application (k8s/argocd/bootstrap), which
deploys both Traefiks and the chart from the Git repository with k8s/argocd/envs/<env>.yaml, i.e. the images the
CI pipeline of that environment pushed (github: GHCR, gitlab: the GitLab registry). A cluster runs either mode:
run down.py before switching.
Needs docker, kind, kubectl, helm and Python 3 on the PATH.

Environment:
  KIND_CLUSTER   cluster name                         (default booksmanagement, as in cluster.yaml)
  BM_NAMESPACE   namespace of the application         (default booksmanagement)
  SKIP_BUILD=1   don't build the images, only load the existing ones
  HELM_ARGS      extra arguments for the application's helm upgrade, e.g. "--set networkPolicies.enabled=false"
  GITOPS         github | gitlab (k8s/argocd/envs/<env>.yaml): GitOps mode with Argo CD
  GITOPS_REPO    Git repository Argo CD follows   (default: git remote origin, as https)
  GITOPS_BRANCH  its branch                       (default master)
  GIT_TOKEN      read token for a private repository (+ GIT_USER, default git)
  REGISTRY_USER, REGISTRY_TOKEN  pull credentials for private images (secret bm-registry; REGISTRY_SERVER default
                 ghcr.io or registry.gitlab.com)
"""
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
TRAEFIK_CHART_VERSION = "43.1.0"  # also in k8s/argocd/bootstrap/values.yaml
ARGOCD_CHART_VERSION = "10.20.12"
HEADLAMP_CHART_VERSION = "0.46.0"

# compose service -> image (docker-compose.yaml and docker-compose.mfe.yaml build them)
IMAGES = [
    "bm/author-service:1.0",
    "bm/publication-service:1.0",
    "bm/frontend-spa:1.0",
    "bm/frontend-spa-react:1.0",
    "bm/shell:1.0",
    "bm/authors-mfe:1.0",
    "bm/publications-mfe:1.0",
]
COMPOSE_SERVICES = ["author-service", "publication-service", "frontend-spa", "frontend-spa-react"]
MFE_COMPOSE_SERVICES = ["shell", "authors-mfe", "publications-mfe"]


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


def install_headlamp() -> None:
    step("Headlamp (Kubernetes dashboard)")
    h("upgrade", "--install", "headlamp", "headlamp/headlamp", "--version", HEADLAMP_CHART_VERSION,
      "-n", "headlamp", "--create-namespace", "-f", KIND_DIR / "headlamp-values.yaml")


def gitops(env_name: str) -> None:
    """GitOps mode: Headlamp, Argo CD, credentials, then the root Application (k8s/argocd/bootstrap); Argo CD deploys
    the rest from Git."""
    repo = env("GITOPS_REPO") or run("git", "-C", ROOT, "remote", "get-url", "origin", capture=True).stdout.strip()
    # an ssh remote -> https (Argo CD has no ssh key)
    if m := re.fullmatch(r"git@([^:]+):(.*)", repo):
        repo = f"https://{m.group(1)}/{m.group(2)}"
    branch = env("GITOPS_BRANCH", "master")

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
  destination:
    server: https://kubernetes.default.svc
    namespace: argocd
  syncPolicy:
    automated: {{prune: true, selfHeal: true}}
""")

    print(f"""
Argo CD deploys the stack from {repo} ({branch}, k8s/argocd/envs/{env_name}.yaml); the first sync takes several minutes.
  Argo CD                 http://argocd.localhost:14200 (once Traefik runs), user admin, password:
                          kubectl --context {CONTEXT} -n argocd get secret argocd-initial-admin-secret -o jsonpath='{{.data.password}}' | base64 -d
  SPA + APIs (Traefik)    http://localhost:14200
  React SPA               http://react.localhost:14200
  micro-frontends         http://localhost:14300 (own Traefik)
  Keycloak                http://localhost:18180        demo login: librarian@bm.local / librarian
  Mailpit                 http://localhost:18025
  Traefik dashboard       http://localhost:18080/dashboard/
  Grafana                 http://grafana.localhost:14200 (logs, metrics, traces), admin / admin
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
    run("helm", "repo", "update", "traefik", "headlamp", "argo", capture=True)

    # A cluster runs one mode: the Helm releases below or Argo CD (GitOps); both would fight over the same resources.
    if gitops_env := env("GITOPS"):
        if h("status", "booksmanagement", "-n", NS, check=False, quiet=True).returncode == 0:
            fail("The cluster runs the Helm releases of up.py: run k8s/kind/down.py first (deletes the data).")
        if not (ROOT / f"k8s/argocd/envs/{gitops_env}.yaml").is_file():
            fail(f"no k8s/argocd/envs/{gitops_env}.yaml")
        gitops(gitops_env)
        return
    if k("get", "application", "booksmanagement-root", "-n", "argocd", check=False, quiet=True).returncode == 0:
        fail("The cluster is managed by Argo CD: run k8s/kind/down.py first, or up.py with GITOPS=<env>.")

    step("Traefik (ingress controller)")
    h("upgrade", "--install", "traefik", "traefik/traefik", "--version", TRAEFIK_CHART_VERSION,
      "-n", "traefik", "--create-namespace", "-f", KIND_DIR / "traefik-values.yaml", *traefik_otlp_endpoints(),
      "--wait", "--timeout", "5m")

    install_headlamp()

    if env("SKIP_BUILD") != "1":
        step("Building the images (docker compose build)")
        run("docker", "compose", "build", *COMPOSE_SERVICES, cwd=ROOT)
        run("docker", "compose", "-f", "docker-compose.mfe.yaml", "build", *MFE_COMPOSE_SERVICES, cwd=ROOT)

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
          *shlex.split(env("HELM_ARGS")))

    # After the chart: an older release of it may still hold NodePort 30300 (the SPA's, before the SPA moved behind the
    # application's Traefik); the upgrade frees it.
    step("Traefik for the micro-frontends (their own ingress controller)")
    h("upgrade", "--install", "traefik-mfe", "traefik/traefik", "--version", TRAEFIK_CHART_VERSION,
      "-n", "traefik-mfe", "--create-namespace", "-f", KIND_DIR / "traefik-mfe-values.yaml", "--wait",
      "--timeout", "5m")

    step("Waiting for the application")
    rollout = subprocess.run(["kubectl", "--context", CONTEXT, "-n", NS, "rollout", "status", "deploy/author-service",
                              "deploy/publication-service", "deploy/keycloak", "--timeout", "10m"],
                             stderr=subprocess.DEVNULL)
    if rollout.returncode != 0:
        k("-n", NS, "get", "pods")

    print(f"""
Books management on kind ({CONTEXT}, namespace {NS}):
  SPA + APIs (Traefik)    http://localhost:14200        Swagger UI: http://author-service.localhost:14200/swagger-ui.html
  React SPA               http://react.localhost:14200
  micro-frontends         http://localhost:14300 (own Traefik)
  Keycloak                http://localhost:18180        demo login: librarian@bm.local / librarian
  Mailpit                 http://localhost:18025
  Traefik dashboard       http://localhost:18080/dashboard/
  Grafana                 http://grafana.localhost:14200 (logs, metrics, traces), admin / admin
  Headlamp (k8s UI)       http://localhost:18090        token: kubectl --context {CONTEXT} create token headlamp -n headlamp""")


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as e:
        sys.exit(e.returncode)
