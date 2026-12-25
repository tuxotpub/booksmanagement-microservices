"""The local kind cluster: the workloads of the Helm chart (k8s/helm/booksmanagement)."""
from diagrams import Cluster
from diagrams.k8s.compute import DS, Deploy, Job, STS
from diagrams.k8s.network import Ing
from diagrams.onprem.client import User
from diagrams.onprem.network import Traefik

from style import EVENTS, HTTP, TELEMETRY, flow, picture

with picture("arch_kubernetes", "Deployment: kind cluster (Helm)"):
    user = User("Browser")
    with Cluster("kind cluster (one node; host ports = compose ports + 10000)"):
        with Cluster("namespace traefik"):
            traefik = Traefik("Traefik (ingress controller)\n:14200, dashboard :18080")
        with Cluster("namespace headlamp"):
            headlamp = Deploy("headlamp\n:18090")
        with Cluster("namespace booksmanagement (NetworkPolicies: default deny ingress)"):
            with Cluster("UIs (NodePort)"):
                spas = Deploy("frontend-spa :14400\nfrontend-spa-react :14500")
                shell = Deploy("shell\n:14300")
                remotes = Deploy("authors-mfe\npublications-mfe")
            ingress = Ing("Ingress + Middlewares\n(api-cors, ...)")
            services = Deploy("author-service,\npublication-service\n3 replicas each")
            keycloak = Deploy("keycloak\n:18180")
            mailpit = Deploy("mailpit\n:18025")
            kafka = STS("kafka-broker\n3 replicas")
            connect = Deploy("connect\n(Debezium)")
            init = Job("connect-init-<revision>")
            kafka_ui = Deploy("kafka-ui\n(optional)")
            postgres = STS("postgres\nauthor_db, publication_db, keycloak")
            fluent_bit = DS("fluent-bit")
            lgtm = STS("lgtm\n(Grafana)")

    user >> flow(color=HTTP) >> [spas, shell]
    user >> flow("/api, *.localhost", HTTP) >> traefik
    user >> flow("OIDC", HTTP) >> keycloak
    user >> flow(color=HTTP) >> headlamp
    shell >> flow("/mfe/<name>/", HTTP) >> remotes
    traefik >> flow("routes by", HTTP) >> ingress
    ingress >> flow(color=HTTP) >> services
    ingress >> flow("grafana.localhost", HTTP) >> lgtm
    ingress >> flow("kafka-ui.localhost", HTTP) >> kafka_ui
    services >> flow("JDBC") >> postgres
    services - flow("consume, replies", EVENTS, both=True) - kafka
    services >> flow("JWKS", HTTP) >> keycloak
    services >> flow("OTLP, logs", TELEMETRY, style="dashed") >> fluent_bit
    fluent_bit >> flow("OTLP, Loki", TELEMETRY, style="dashed") >> lgtm
    traefik >> flow("OTLP", TELEMETRY, style="dashed") >> lgtm
    connect >> flow("WAL", EVENTS) >> postgres
    connect >> flow("events", EVENTS) >> kafka
    init >> flow() >> connect
    kafka_ui >> flow() >> [kafka, connect]
    keycloak >> flow("JDBC") >> postgres
    keycloak >> flow("SMTP") >> mailpit
