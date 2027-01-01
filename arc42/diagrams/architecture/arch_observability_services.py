"""Telemetry of the services (over Fluent Bit) and Traefik to the Grafana backend."""
from diagrams import Cluster
from diagrams.onprem.logging import Fluentbit, Loki
from diagrams.onprem.monitoring import Grafana, Prometheus
from diagrams.onprem.network import Traefik
from diagrams.onprem.tracing import Tempo
from diagrams.programming.language import Java, Kotlin

from style import EVENTS, HTTP, flow, picture

with picture("arch_observability_services", "Observability of the services: traces, metrics and logs", direction="LR"):
    with Cluster("Services"):
        services = [Java("author-service"), Kotlin("publication-service")]
    traefik = Traefik("Traefik")
    fluent_bit = Fluentbit("fluent-bit\n:4318")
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
    [tempo, prometheus, loki] >> flow() >> grafana
