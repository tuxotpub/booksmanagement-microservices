"""Changes and saga replies between the services, in both directions."""
from diagrams import Cluster
from diagrams.onprem.database import Postgresql
from diagrams.onprem.queue import Kafka
from diagrams.programming.language import Java, Kotlin

from style import DELIVERY, EVENTS, Debezium, flow, picture

with picture("arch_messaging", "Reference sync: changes over Debezium, saga replies over the OutboxRelay",
             direction="LR"):
    for service, icon, other, key, other_key in (("author", Java, "publication", "ISNI", "ISBN"),
                                                 ("publication", Kotlin, "author", "ISBN", "ISNI")):
        receiver_icon = Kotlin if icon is Java else Java
        with Cluster(f"Sent by {service}-service"):
            sender = icon(f"{service}-service")
            with Cluster(f"{service}_db (same transaction as the change)"):
                outbox = Postgresql("bm.outbox")
                replies = Postgresql("bm.reply_outbox")
            debezium = Debezium("Debezium Connect")
            relay = icon("OutboxRelay\n(every second)")
            with Cluster("Kafka"):
                events_topic = Kafka(f"{service}.events\n(key {key})")
                replies_topic = Kafka(f"{service}.replies\n(key {other_key})")
        receiver = receiver_icon(f"{other}-service\n(receives)")
        sender >> flow("change", EVENTS) >> outbox
        outbox >> flow("WAL", EVENTS) >> debezium
        debezium >> flow(color=EVENTS) >> events_topic
        events_topic >> flow(color=EVENTS) >> receiver
        sender >> flow("reply", DELIVERY) >> replies
        replies >> flow("oldest first", DELIVERY) >> relay
        relay >> flow(color=DELIVERY) >> replies_topic
        replies_topic >> flow(color=DELIVERY) >> receiver
