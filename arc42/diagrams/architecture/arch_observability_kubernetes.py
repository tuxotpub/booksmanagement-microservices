"""Telemetry of Kubernetes itself: two OpenTelemetry Collectors to the Grafana backend (Helm chart only)."""
from diagrams import Cluster
from diagrams.k8s.compute import DS, Deploy, Pod
from diagrams.k8s.controlplane import API, Kubelet
from diagrams.onprem.logging import Loki
from diagrams.onprem.monitoring import Grafana, Prometheus

from style import EVENTS, HTTP, flow, picture

with picture("arch_observability_kubernetes", "Observability of Kubernetes: metrics, logs and events", direction="LR"):
    with Cluster("Every node"):
        kubelet = Kubelet("kubelet")
        containers = Pod("all containers\nexcept the two services")
        otel_agent = DS("otel-agent")
    api = API("Kubernetes API")
    otel_cluster = Deploy("otel-cluster\n(one pod)")
    with Cluster("lgtm (grafana/otel-lgtm)"):
        prometheus = Prometheus("Prometheus\n(metrics)")
        loki = Loki("Loki\n(logs, events)")
        grafana = Grafana("Grafana\ngrafana.localhost")

    kubelet >> flow("node, pod, container metrics", HTTP) >> otel_agent
    containers >> flow("log files (tail)", EVENTS, style="dashed") >> otel_agent
    api >> flow("workload state", HTTP) >> otel_cluster
    api >> flow("events", EVENTS, style="dashed") >> otel_cluster
    otel_agent >> flow("metrics", HTTP) >> prometheus
    otel_agent >> flow("logs", EVENTS, style="dashed") >> loki
    otel_cluster >> flow("metrics", HTTP) >> prometheus
    otel_cluster >> flow("events", EVENTS, style="dashed") >> loki
    [prometheus, loki] >> flow() >> grafana
