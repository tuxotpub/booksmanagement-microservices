"""The local kind cluster: the workloads of the Helm chart (k8s/helm/booksmanagement), grouped by role.

Left out on purpose, to keep the picture readable: Traefik's routes to Grafana and kafka-ui (their labels
show the host names), its telemetry (arch_observability_services, arch_observability_kubernetes) kafka-ui -> connect
and postgres-replica -> postgres.
"""
from diagrams import Cluster
from diagrams.k8s.compute import DS, Deploy, Job, STS
from diagrams.onprem.client import User
from diagrams.onprem.network import Traefik

from style import EVENTS, HTTP, TELEMETRY, flow, picture

UIS, APIS, IDENTITY = "UIs (NodePort)", "APIs", "Identity (NodePort)"
MESSAGING, DATA, OBSERVABILITY = "Messaging", "Data", "Observability"


def into(group: str) -> dict[str, str]:
    """The arrow ends at the frame of the group instead of at the workload in it."""
    return {"lhead": f"cluster_{group}"}


with picture("arch_kubernetes", "Deployment: kind cluster (Helm)", direction="LR", compound="true", nodesep="0.4",
             ranksep="1.3"):
    user = User("Browser")
    with Cluster("kind cluster (control plane + 2 workers; host ports = compose ports + 10000)"):
        with Cluster("namespace headlamp"):
            headlamp = Deploy("headlamp\n:18090")
        with Cluster("namespace traefik"):
            traefik = Traefik("Traefik (Gateway)\n:14200\ndashboard :18080")
        # Graphviz stacks the groups in the order of their declaration: this one has no crossing arrows
        with Cluster("namespace booksmanagement (NetworkPolicies: default deny ingress)"):
            with Cluster(UIS):
                spas = Deploy("frontend-spa\n:14400\nfrontend-spa-react\n:14500")
                shell = Deploy("shell\n:14300")
                remotes = Deploy("authors-mfe\npublications-mfe")
            with Cluster(IDENTITY):
                keycloak = Deploy("keycloak\n:18180")
                mailpit = Deploy("mailpit\n:18025")
            with Cluster(APIS):
                services = Deploy("author-service\npublication-service\n3-6 replicas each")
            with Cluster(OBSERVABILITY):
                fluent_bit = DS("fluent-bit")
                otel = DS("otel-agent (per node)\notel-cluster (1 pod)")
                lgtm = STS("lgtm (Grafana)\ngrafana.localhost")
            with Cluster(MESSAGING):
                kafka = STS("kafka-broker\n3 replicas")
                connect = Deploy("connect\n(Debezium)")
                init = Job("connect-init\n-<revision>")
                kafka_ui = Deploy("kafka-ui (optional)\nkafka-ui.localhost")
            with Cluster(DATA):
                postgres = STS("postgres\nauthor_db\npublication_db\nkeycloak")
                replica = STS("postgres-replica\n(optional)")
                redis = Deploy("redis")

    # The order of the two ends decides the columns: "a << b" is an arrow from b to a with a on the left
    user >> flow(color=HTTP) >> headlamp
    user >> flow("/api, *.localhost", HTTP) >> traefik
    user >> flow("OIDC", HTTP) >> keycloak
    user >> flow(color=HTTP, **into(UIS)) >> shell
    traefik >> flow("HTTPRoutes +\nMiddlewares", HTTP) >> services
    services >> flow("OTLP, logs", TELEMETRY, style="dashed") >> fluent_bit
    fluent_bit >> flow(color=TELEMETRY, style="dashed") >> lgtm
    otel >> flow("cluster telemetry", TELEMETRY, style="dashed") >> lgtm
    services - flow("consume, replies", EVENTS, both=True) - kafka
    services >> flow("JDBC") >> postgres
    services >> flow("anonymous lists") >> replica
    services >> flow("cache") >> redis
    services >> flow("JWKS", HTTP, constraint="false") >> keycloak
    keycloak >> flow("JDBC") >> postgres
    keycloak >> flow("SMTP") >> mailpit
    shell >> flow("/mfe/<name>/", HTTP) >> remotes
    kafka << flow() << kafka_ui
    kafka << flow("events", EVENTS) << connect
    postgres << flow("WAL", EVENTS) << connect
    connect << flow() << init
