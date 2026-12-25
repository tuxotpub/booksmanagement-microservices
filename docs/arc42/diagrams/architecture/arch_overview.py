"""The big picture for newcomers (readme)."""
from diagrams import Cluster
from diagrams.onprem.client import User
from diagrams.onprem.database import Postgresql
from diagrams.onprem.network import Nginx, Traefik
from diagrams.onprem.queue import Kafka
from diagrams.programming.language import Java, Kotlin

from style import EVENTS, HTTP, Keycloak, flow, picture

with picture("arch_overview", "Books Manager: the path of a click"):
    you = User("You (web browser)")
    login = Keycloak("Keycloak\n(login server)")
    page = Nginx("Web page")
    door = Traefik("Traefik\n(the front door)")
    with Cluster("The two backend programs"):
        authors = Java("author-service")
        books = Kotlin("publication-service")
    author_db = Postgresql("author database")
    kafka = Kafka("Kafka\n(changes and answers)")
    book_db = Postgresql("publication database")

    you >> flow("opens", HTTP) >> page
    page >> flow("login", HTTP) >> login
    page >> flow("asks for data", HTTP) >> door
    door >> flow("authors", HTTP) >> authors
    door >> flow("books", HTTP) >> books
    authors >> flow() >> author_db
    books >> flow() >> book_db
    authors - flow(color=EVENTS, both=True) - kafka
    books - flow(color=EVENTS, both=True) - kafka
