#!/usr/bin/env python3
"""Runs the books management stack on a local kind cluster without Helm (idempotent: re-run it after a code change).
The same cluster, ports and resources as k8s/kind/up.py, but applied with kubectl from manifests rendered beforehand:
  k8s/kubectl/traefik.yaml, headlamp.yaml   the API gateway and the Kubernetes dashboard
  k8s/kubectl/metrics-server.yaml           CPU usage for the services' autoscaling
  k8s/helm/booksmanagement.yaml             the application, rendered from the chart with its default values
Change the chart, never these files, then regenerate them (command in each header; only that needs Helm).
HTTPS (TLS=1), the mesh (MESH=1), Argo CD (GITOPS) and other values (HELM_ARGS, BM_NAMESPACE) need k8s/kind/up.py. A cluster
runs either script's stack: run down.py before switching.
Needs docker, kind, kubectl and Python 3 on the PATH.

Environment:
  KIND_CLUSTER   cluster name                    (default booksmanagement)
  SKIP_BUILD=1   don't build the images, only load the existing ones
  KAFKA_UI=1     also install the Kafka UI (no login). Set it on every run: without it, the Kafka UI is removed
"""
import json
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
KUBECTL_DIR = ROOT / "k8s/kubectl"
APP_MANIFEST = ROOT / "k8s/helm/booksmanagement.yaml"
CLUSTER = os.environ.get("KIND_CLUSTER") or "booksmanagement"
CONTEXT = f"kind-{CLUSTER}"
NS = "booksmanagement"  # fixed: the rendered manifests contain it (host names, log paths)
KAFKA_UI = os.environ.get("KAFKA_UI") == "1"
UNSUPPORTED = ("TLS", "MESH", "GITOPS", "HELM_ARGS", "BM_NAMESPACE")  # settings of k8s/kind/up.py
TRAEFIK_VERSION = "v3.8.0"  # the image's version in traefik.yaml
TRAEFIK_CRDS = (f"https://raw.githubusercontent.com/traefik/traefik/{TRAEFIK_VERSION}/docs/content/reference/"
                "dynamic-configuration/kubernetes-crd-definition-v1.yml")

GATEWAY_API_VERSION = "v1.7.0"  # the one Traefik's version supports; also in k8s/kind/up.py
GATEWAY_API_CRDS = ("https://github.com/kubernetes-sigs/gateway-api/releases/download/"
                    f"{GATEWAY_API_VERSION}/standard-install.yaml")


def step(message: str) -> None:
    print(f"\n==> {message}", flush=True)


def run(*args, **kwargs) -> subprocess.CompletedProcess:
    return subprocess.run([str(a) for a in args], text=True, **{"check": True, **kwargs})


def output(*args) -> str:
    return run(*args, stdout=subprocess.PIPE).stdout.strip()


def k(*args, **kwargs) -> subprocess.CompletedProcess:
    return run("kubectl", "--context", CONTEXT, *args, **kwargs)


def apply(namespace: str, source, **kwargs) -> None:
    """Server-side: Traefik's CRDs are too big for the annotation of a client-side apply."""
    k("apply", "--server-side", "--force-conflicts", "-n", namespace, "-f", source, **kwargs)


def create_namespace(name: str) -> None:
    apply(name, "-", input=json.dumps({"apiVersion": "v1", "kind": "Namespace", "metadata": {"name": name}}))


def app_resources(image_ids: dict[str, str]) -> list[dict]:
    """The application's manifest with the image ids as pod annotations: the tags stay the same across builds, so the id
    is what rolls the pods of a rebuilt image (the chart's value imageIds)."""
    # kubectl as the YAML parser (Python's standard library has none); it prints one JSON object after the other
    text = output("kubectl", "--context", CONTEXT, "-n", NS, "create", "--dry-run=client", "--validate=false",
                  "-o", "json", "-f", APP_MANIFEST)
    decoder, resources, position = json.JSONDecoder(), [], 0
    while position < len(text):
        resource, position = decoder.raw_decode(text, position)
        resources += resource["items"] if resource["kind"] == "List" else [resource]
        while position < len(text) and text[position].isspace():
            position += 1
    for resource in resources:
        if resource["kind"] == "Deployment":
            template = resource["spec"]["template"]
            image_id = image_ids.get(template["spec"]["containers"][0]["image"])
            if image_id:
                annotations = template["metadata"].get("annotations") or {}
                template["metadata"]["annotations"] = {**annotations, "booksmanagement/image-id": image_id}
    return resources


def is_kafka_ui(resource: dict) -> bool:
    return resource["metadata"]["name"] in ("kafka-ui", "kafka-ui-ingress")


def main() -> None:
    for tool in ("docker", "kind", "kubectl"):
        if shutil.which(tool) is None:
            sys.exit(f"missing: {tool}")
    if ignored := [name for name in UNSUPPORTED if os.environ.get(name)]:
        sys.exit(f"{', '.join(ignored)}: only supported by k8s/kind/up.py (Helm)")

    step(f"kind cluster {CLUSTER}")
    if CLUSTER in output("kind", "get", "clusters").splitlines():
        print("exists")
    else:
        run("kind", "create", "cluster", "--name", CLUSTER, "--config", ROOT / "k8s/kind/cluster.yaml")
    # Helm keeps its releases (Argo CD's too) in Secrets with this label
    if output("kubectl", "--context", CONTEXT, "get", "secrets", "-A", "-l", "owner=helm", "-o", "name"):
        sys.exit("The cluster runs the Helm releases of k8s/kind/up.py: run down.py first (deletes the data).")

    step("Traefik (API gateway)")
    create_namespace("traefik")
    apply("traefik", GATEWAY_API_CRDS)
    apply("traefik", TRAEFIK_CRDS)
    k("wait", "--for=condition=Established", "--timeout=60s", "crd/middlewares.traefik.io", "crd/ingressroutes.traefik.io",
      "crd/gatewayclasses.gateway.networking.k8s.io", "crd/gateways.gateway.networking.k8s.io",
      "crd/httproutes.gateway.networking.k8s.io")
    apply("traefik", KUBECTL_DIR / "traefik.yaml")
    k("-n", "traefik", "rollout", "status", "deploy/traefik", "--timeout=5m")

    step("metrics-server (CPU usage for the services' autoscaling)")
    apply("kube-system", KUBECTL_DIR / "metrics-server.yaml")

    step("Headlamp (Kubernetes dashboard)")
    create_namespace("headlamp")
    apply("headlamp", KUBECTL_DIR / "headlamp.yaml")

    # bm/<compose service>:<tag>
    images = sorted(set(re.findall(r"image: (bm/\S+)", APP_MANIFEST.read_text())))
    if os.environ.get("SKIP_BUILD") != "1":
        step("Building the images (docker compose build)")
        run("docker", "compose", "build", *[re.split("[/:]", image)[1] for image in images], cwd=ROOT)

    step("Loading the images into kind")
    for image in images:
        run("kind", "load", "docker-image", "--name", CLUSTER, image)
    image_ids = {image: output("docker", "image", "inspect", "-f", "{{.Id}}", image) for image in images}

    step(f"Application (namespace {NS})")
    create_namespace(NS)
    resources = app_resources(image_ids)
    if not KAFKA_UI:
        unwanted = [r for r in resources if is_kafka_ui(r)]
        resources = [r for r in resources if not is_kafka_ui(r)]
        k("-n", NS, "delete", "--ignore-not-found", "-f", "-",
          input=json.dumps({"apiVersion": "v1", "kind": "List", "items": unwanted}))
    # a Job can't be changed: created again on every run, it registers the connectors again (idempotent)
    jobs = [r["metadata"]["name"] for r in resources if r["kind"] == "Job"]
    k("-n", NS, "delete", "job", "--ignore-not-found", *jobs)
    apply(NS, "-", input=json.dumps({"apiVersion": "v1", "kind": "List", "items": resources}))

    step("Waiting for the application")
    if k("-n", NS, "rollout", "status", "deploy/author-service", "deploy/publication-service", "deploy/keycloak",
         "--timeout=10m", check=False).returncode != 0:
        k("-n", NS, "get", "pods")
        sys.exit("The application isn't ready yet.")

    print(f"""
Books management on kind ({CONTEXT}, namespace {NS}):
  micro-frontends         http://localhost:14300
  SPA                     http://localhost:14400
  React SPA               http://localhost:14500
  APIs (Traefik)          http://localhost:14200/api    Swagger UI: http://author-service.localhost:14200/swagger-ui.html
  Keycloak                http://localhost:18180        demo login: librarian@bm.local / librarian
  Mailpit                 http://localhost:18025
  Traefik dashboard       http://localhost:18080/dashboard/
  Grafana                 http://grafana.localhost:14200 (logs, metrics, traces), admin / admin
  Headlamp (k8s UI)       http://localhost:18090        token: kubectl --context {CONTEXT} create token headlamp -n headlamp"""
          + ("\n  Kafka UI                http://kafka-ui.localhost:14200" if KAFKA_UI else ""))


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as e:
        sys.exit(e.returncode)
