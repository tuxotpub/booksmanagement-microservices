"""The Docker compose host: containers in their main network (docker-compose.yaml)."""
from diagrams import Cluster
from diagrams.onprem.client import User
from diagrams.onprem.database import Postgresql
from diagrams.onprem.inmemory import Redis
from diagrams.onprem.logging import Fluentbit
from diagrams.onprem.monitoring import Grafana
from diagrams.onprem.network import Nginx, Traefik
from diagrams.onprem.queue import Kafka
from diagrams.programming.framework import Angular, React
from diagrams.programming.language import Bash, Java, Kotlin

from style import (EVENTS, HTTP, TELEMETRY, Debezium, Keycloak, Mailpit, Portainer, SocketProxy, flow, picture)

with picture("arch_compose", "Deployment: Docker compose host (local / staging)"):
    user = User("Browser")
    with Cluster("Docker host"):
        with Cluster("bm-ui"):
            spa = Angular("frontend-spa\n:4400")
            react = React("frontend-spa-react\n:4500")
            shell = Angular("shell\n:4300")
            remotes = [Nginx("authors-mfe"), Nginx("publications-mfe")]
        with Cluster("bm-edge"):
            traefik = Traefik("traefik\n:4200 /api\ndashboard 127.0.0.1:8080")
        with Cluster("socket-proxy (internal)"):
            proxy = SocketProxy("socket-proxy\n(read-only)")
        with Cluster("bm-backend (internal)"):
            authors = Java("author-service\n3 replicas")
            publications = Kotlin("publication-service\n3 replicas")
        with Cluster("bm-identity"):
            keycloak = Keycloak("keycloak\n:8180")
            mailpit = Mailpit("mailpit\n:8025")
        with Cluster("bm-messaging"):
            kafka = Kafka("kafka-1, kafka-2, kafka-3\n(KRaft)")
            connect = Debezium("connect\n(Debezium)")
            init = Bash("connect-init\n(registers connectors, exits)")
            kafka_ui = Kafka("kafka-ui (optional)\n127.0.0.1:8090")
        with Cluster("bm-author-data, bm-publication-data,\nbm-keycloak-data (internal)"):
            postgres = Postgresql("postgres\nauthor_db, publication_db, keycloak")
            replica = Postgresql("postgres-replica (optional)\n127.0.0.1:5433")
        with Cluster("bm-cache"):
            redis = Redis("redis\n127.0.0.1:6379")
        with Cluster("bm-observability"):
            fluent_bit = Fluentbit("fluent-bit\nOTLP 127.0.0.1:4318")
            lgtm = Grafana("lgtm\n127.0.0.1:3000")
        with Cluster("bm-tools"):
            Portainer("portainer (optional)\n127.0.0.1:9443")

    user >> flow(color=HTTP) >> [spa, react, shell]
    user >> flow("/api (CORS)", HTTP) >> traefik
    user >> flow("OIDC", HTTP) >> keycloak
    shell >> flow("/mfe/<name>/", HTTP) >> remotes
    traefik >> flow("Docker API") >> proxy
    traefik >> flow("/api/authors", HTTP) >> authors
    traefik >> flow("/api/books", HTTP) >> publications
    for service in (authors, publications):
        service >> flow("JDBC") >> postgres
        service >> flow("anonymous lists") >> replica
        service >> flow("cache") >> redis
        service - flow("consume, replies", EVENTS, both=True) - kafka
        service >> flow("JWKS", HTTP) >> keycloak
        service >> flow("OTLP, logs", TELEMETRY, style="dashed") >> fluent_bit
    connect >> flow("WAL", EVENTS) >> postgres
    replica >> flow("replication") >> postgres
    connect >> flow("events", EVENTS) >> kafka
    init >> flow() >> connect
    kafka_ui >> flow() >> [kafka, connect]
    keycloak >> flow("JDBC") >> postgres
    keycloak >> flow("SMTP") >> mailpit
    fluent_bit >> flow("OTLP, Loki", TELEMETRY, style="dashed") >> lgtm
    traefik >> flow("OTLP", TELEMETRY, style="dashed") >> lgtm
