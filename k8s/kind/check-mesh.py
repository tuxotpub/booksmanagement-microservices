#!/usr/bin/env python3
"""Shows which connections between the pods of the kind cluster run over mutual TLS (MESH=1 k8s/kind/up.py), from the metrics
of Istio's node proxies (ztunnel). Read-only. Use the application for a minute first: only connections made since ztunnel
started count.
Exit code 1: a plaintext connection to a pod that must not accept any, or a component without a mutual TLS connection yet.
Needs kubectl and Python 3.
  k8s/kind/check-mesh.py        (KIND_CLUSTER, BM_NAMESPACE as in up.py)
"""
import json
import os
import re
import subprocess
import sys
from collections import Counter

CONTEXT = f"kind-{os.environ.get('KIND_CLUSTER') or 'booksmanagement'}"
NS = os.environ.get("BM_NAMESPACE") or "booksmanagement"
METRIC = re.compile(r"^istio_tcp_connections_(opened|closed)_total\{(.*)\} (\S+)")
LABEL = re.compile(r'(\w+)="((?:[^"\\]|\\.)*)"')
# reached by the browser through a node port (templates/mesh.yaml)
BROWSER = {"frontend-spa", "frontend-spa-react", "shell", "keycloak", "mailpit"}
# must have been seen over mutual TLS (lgtm and fluent-bit: OTLP, logs)
EXPECTED = {"kafka-broker", "postgres", "connect", "keycloak", "author-service", "publication-service", "fluent-bit", "lgtm"}


def kubectl(*args: str) -> str:
    return subprocess.run(["kubectl", "--context", CONTEXT, *args], check=True, stdout=subprocess.PIPE, text=True).stdout


def main() -> None:
    pods = json.loads(kubectl("-n", "istio-system", "get", "pods", "-l", "app=ztunnel", "-o", "json"))["items"]
    if not pods:
        sys.exit("no ztunnel pods: the cluster runs without the mesh (MESH=1 k8s/kind/up.py)")

    opened: Counter = Counter()
    rejected: Counter = Counter()  # ztunnel counts them as opened first, then as closed with the flag DENY
    for pod in pods:
        name = pod["metadata"]["name"]
        for line in kubectl("get", "--raw", f"/api/v1/namespaces/istio-system/pods/{name}:15020/proxy/metrics").splitlines():
            if not (match := METRIC.match(line)):
                continue
            label = dict(LABEL.findall(match.group(2)))
            # as the receiving side saw it, so each connection counts once
            if label.get("reporter") != "destination" or label.get("destination_workload_namespace") != NS:
                continue
            key = (label["destination_workload"], label.get("source_workload", "unknown"),
                   label.get("connection_security_policy") == "mutual_tls")
            if match.group(1) == "opened":
                opened[key] += int(float(match.group(3)))
            elif label.get("response_flags") == "DENY":
                rejected[key] += int(float(match.group(3)))

    print(f"{'to':22} {'from':22} {'connections':>11}  encryption")
    leaks, secured = [], set()
    for (to, source, mtls), count in sorted(opened.items()):
        if denied := rejected[(to, source, mtls)]:
            print(f"{to:22} {source:22} {denied:11}  rejected ({'policy' if mtls else 'plaintext'})")
        count -= denied
        if count <= 0:
            continue
        if mtls:
            note = "mutual TLS"
            secured.add(to)
        elif to in BROWSER:
            note = "outside the mesh (browser, node port)"
        else:
            note = "PLAINTEXT"
            leaks.append(to)
        print(f"{to:22} {source:22} {count:11}  {note}")

    missing = EXPECTED - secured
    if leaks:
        print(f"\nPlaintext connections to: {', '.join(sorted(set(leaks)))}")
    if missing:
        print(f"\nNo mutual TLS connection seen yet to: {', '.join(sorted(missing))} (use the application, then run this again)")
    if leaks or missing:
        sys.exit(1)
    print("\nAll connections between the pods use mutual TLS.")


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as e:
        sys.exit(e.returncode)
