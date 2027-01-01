"""Telemetry: the services (over Fluent Bit), Traefik and Kubernetes itself to the Grafana backend."""
from diagrams import Cluster
from diagrams.k8s.compute import DS, Deploy
from diagrams.onprem.logging import Fluentbit, Loki
from diagrams.onprem.monitoring import Grafana, Prometheus
from diagrams.onprem.network import Traefik
from diagrams.onprem.tracing import Tempo
from diagrams.programming.language import Java, Kotlin

from style import EVENTS, HTTP, flow, picture

with picture("arch_observability", "Observability: traces, metrics and logs", direction="LR"):
    with Cluster("Services"):
        services = [Java("author-service"), Kotlin("publication-service")]
    traefik = Traefik("Traefik")
    fluent_bit = Fluentbit("fluent-bit\n:4318")
    with Cluster("Kubernetes only"):
        otel_agent = DS("otel-agent\n(every node)")
        otel_cluster = Deploy("otel-cluster")
    with Cluster("lgtm (grafana/otel-lgtm)"):
        tempo = Tempo("Tempo\n(traces)")
        prometheus = Prometheus("Prometheus\n(metrics)")
        loki = Loki("Loki\n(logs)")
        grafana = Grafana("Grafana\n:3000")

    for service in services:
        service >> flow("traces, metrics (OTLP/HTTP)", HTTP) >> fluent_bit
        service >> flow("JSON logs: stdout, log file (tail)", EVENTS, style="dashed") >> fluent_bit
    fluent_bit >> flow("OTLP", HTTP) >> [tempo, prometheus]
    fluent_bit >> flow("push", EVENTS, style="dashed") >> loki
    traefik >> flow("OTLP/HTTP", HTTP) >> [tempo, prometheus]
    otel_agent >> flow("node, pod metrics", HTTP) >> prometheus
    otel_agent >> flow("other containers' logs", EVENTS, style="dashed") >> loki
    otel_cluster >> flow("workload state", HTTP) >> prometheus
    otel_cluster >> flow("events", EVENTS, style="dashed") >> loki
    [tempo, prometheus, loki] >> flow() >> grafana
