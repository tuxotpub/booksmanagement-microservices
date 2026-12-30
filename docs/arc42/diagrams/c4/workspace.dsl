/*
 * C4 model of Books Manager (Structurizr DSL): one model, four views (context, containers, components of each service).
 * The deployment pictures are not here but in ../architecture (Diagrams). render.py exports the views to C4-PlantUML.
 * Browse it: docker run --rm -p 8080:8080 -v "$PWD":/usr/local/structurizr structurizr/structurizr:2026.10.26 local
 */
workspace "Books Manager" "Manages authors, publications and their n:m relation" {

    model {
        visitor = person "Visitor" "Browses authors and publications, not signed in"
        librarian = person "Librarian" "Maintains the whole catalogue (the only role)"
        keycloakAdmin = person "Keycloak administrator" "Grants the librarian role" "External"

        keycloak = softwareSystem "Keycloak" "Identity provider: sign-in, tokens" "External"
        mail = softwareSystem "Mail server" "Delivers password-reset emails (Mailpit in dev)" "External"

        booksManager = softwareSystem "Books Manager" "Manages authors, publications and their n:m relation" {
            spa = container "frontend-spa" "UI as one single-page app" "Angular 22, nginx"
            react = container "frontend-spa-react" "Same UI as a React single-page app" "React 19, MUI 9, nginx"
            mfe = container "frontend-mfe" "Same UI as shell + authors/publications remotes; the shell proxies to them" "Angular 22, Native Federation, nginx"
            gateway = container "API gateway" "Routes /api/authors, /api/books (catalog), /api/admin/authors, /api/admin/books (admin); CORS, security headers" "Traefik v3"

            authorDb = container "author_db" "bm.author, bm.author_publication, bm.outbox, bm.reply_outbox; bm_aud" "PostgreSQL 17" "Database"
            publicationDb = container "publication_db" "bm.publication, bm.publication_author, bm.outbox, bm.reply_outbox; bm_aud" "PostgreSQL 17" "Database"
            debezium = container "Debezium Connect" "Streams both services' bm.outbox INSERTs from the WAL" "Kafka Connect, Outbox Event Router"
            kafka = container "Kafka" "author.events, publication.events (Debezium); author.replies, publication.replies (relays); *.DLT" "Apache Kafka 4 (KRaft), 3 nodes" "Queue"

            readReplica = container "Read replica" "Streaming copy of author_db and publication_db for anonymous lists (optional)" "PostgreSQL 17" "Database"
            redis = container "Redis" "Cache of the catalog's single reads" "Redis 8" "Database"
            kafkaUi = container "Kafka UI" "Topics, messages, consumer groups, connectors (optional development tool)" "Kafbat UI"
            fluentBit = container "Fluent Bit" "Telemetry agent: OTLP traces/metrics, tails the services' JSON logs" "Fluent Bit"
            lgtm = container "lgtm" "Tempo, Prometheus, Loki, Grafana (development backend)" "grafana/otel-lgtm"

            authorService = container "author-service" "Authors, author side of the saga" "Java, Spring Boot 4" {
                group "adapter.inbound" {
                    authorControllers = component "Author controllers" "AuthorCatalogController /api/authors (public), AuthorAdminController /api/admin/authors (librarians); OpenAPI groups catalog + admin; problems via AuthorWebExceptionHandler" "Spring MVC, DTOs + MapStruct mapper"
                    publicationEventListener = component "PublicationEventListener" "Consumes publication.events (group author-service-events)" "@KafkaListener"
                    publicationReplyListener = component "PublicationReplyListener" "Consumes publication.replies (group author-service-replies)" "@KafkaListener"
                }
                group "application" {
                    authorUseCases = component "AuthorService" "Paged reads, save/update/delete, reference diff; @Transactional" "AuthorQueryUseCase, AuthorCommandUseCase"
                    publicationSync = component "PublicationSyncService" "Applies the other side's changes; confirm / reject (compensation); replies" "PublicationSyncUseCase"
                }
                group "domain" {
                    authorDomain = component "Author domain model" "Author (+ PublicationReference), Isni/Isbn, events, saga replies, domain exceptions" "Java classes (aggregate, references), records"
                }
                group "adapter.outbound" {
                    authorPersistence = component "AuthorPersistenceAdapter" "AuthorRepositoryPort; projections for reads, merges onto managed entity" "JPA, Envers, MapStruct"
                    authorPublisher = component "AuthorOutboxEventPublisher" "AuthorEventPublisherPort (MANDATORY tx); changes: insert + delete bm.outbox; replies: insert bm.reply_outbox" "JPA"
                    authorRelay = component "OutboxRelay (author)" "Sends bm.reply_outbox in seq order to author.replies (key = ISBN), deletes acknowledged rows; stops at the first failure" "scheduled, KafkaTemplate"
                }
                authorConfig = component "config (author)" "SecurityConfig, KafkaErrorHandlingConfig (DLT), OutboxRelayConfig, CacheConfig, OpenAPI" "Spring @Configuration"
            }

            publicationService = container "publication-service" "Publications, publication side of the saga" "Kotlin, Spring Boot 4" {
                group "adapter.inbound" {
                    publicationControllers = component "Publication controllers" "PublicationCatalogController /api/books (public), PublicationAdminController /api/admin/books (librarians); OpenAPI groups catalog + admin; problems via PublicationWebExceptionHandler" "Spring MVC, DTOs + mapper"
                    authorEventListener = component "AuthorEventListener" "Consumes author.events (group publication-service-events)" "@KafkaListener"
                    authorReplyListener = component "AuthorReplyListener" "Consumes author.replies (group publication-service-replies)" "@KafkaListener"
                }
                group "application" {
                    publicationUseCases = component "PublicationService" "Paged reads, save/update/delete, reference diff; @Transactional" "PublicationQueryUseCase, PublicationCommandUseCase"
                    authorSync = component "AuthorSyncService" "Applies the other side's changes; confirm / reject (compensation); replies" "AuthorSyncUseCase"
                }
                group "domain" {
                    publicationDomain = component "Publication domain model" "Publication (+ AuthorReference), Isbn/Isni, events, saga replies, domain exceptions" "Kotlin classes (aggregate, references), data classes"
                }
                group "adapter.outbound" {
                    publicationPersistence = component "PublicationPersistenceAdapter" "PublicationRepositoryPort; projections for reads, merges onto managed entity" "JPA, Envers"
                    publicationPublisher = component "PublicationOutboxEventPublisher" "PublicationEventPublisherPort (MANDATORY tx); changes: insert + delete bm.outbox; replies: insert bm.reply_outbox" "JPA"
                    publicationRelay = component "OutboxRelay (publication)" "Sends bm.reply_outbox in seq order to publication.replies (key = ISNI), deletes acknowledged rows; stops at the first failure" "scheduled, KafkaTemplate"
                }
                publicationConfig = component "config (publication)" "SecurityConfig, KafkaErrorHandlingConfig (DLT), OutboxRelayConfig, CacheConfig, OpenAPI" "Spring @Configuration"
            }
        }

        # System context. The outer relations come first: an implied one is only added where none exists yet.
        visitor -> booksManager "Reads catalogue" "HTTPS"
        librarian -> booksManager "Maintains authors and publications" "HTTPS"
        librarian -> keycloak "Signs in" "OIDC code + PKCE"
        keycloakAdmin -> keycloak "Grants librarian role" "Admin console"
        booksManager -> keycloak "Verifies tokens" "JWKS"
        keycloak -> mail "Sends password-reset emails" "SMTP"

        # Containers
        visitor -> spa "Uses" "HTTPS"
        visitor -> react "Uses" "HTTPS"
        visitor -> mfe "Uses" "HTTPS"
        librarian -> spa "Uses" "HTTPS"
        librarian -> react "Uses" "HTTPS"
        librarian -> mfe "Uses" "HTTPS"
        spa -> gateway "Calls API (cross-origin)" "JSON/HTTPS, Bearer JWT, CORS"
        react -> gateway "Calls API (cross-origin)" "JSON/HTTPS, Bearer JWT, CORS"
        mfe -> gateway "Calls API (cross-origin)" "JSON/HTTPS, Bearer JWT, CORS"
        gateway -> authorService "/api/authors (public), /api/admin/authors (librarian)" "HTTP"
        gateway -> publicationService "/api/books (public), /api/admin/books (librarian)" "HTTP"
        authorService -> authorDb "Reads/writes in one tx with outbox" "JDBC"
        publicationService -> publicationDb "Reads/writes in one tx with outbox" "JDBC"
        authorService -> readReplica "Reads lists (anonymous)" "JDBC"
        publicationService -> readReplica "Reads lists (anonymous)" "JDBC"
        readReplica -> authorDb "Follows" "streaming replication"
        readReplica -> publicationDb "Follows" "streaming replication"
        debezium -> authorDb "Reads WAL (bm.outbox)" "logical replication"
        debezium -> publicationDb "Reads WAL (bm.outbox)" "logical replication"
        debezium -> kafka "Publishes author.events, publication.events" "Kafka"
        authorService -> kafka "Consumes publication.events/.replies; sends author.replies (key ISBN)" "Kafka"
        publicationService -> kafka "Consumes author.events/.replies; sends publication.replies (key ISNI)" "Kafka"
        authorService -> redis "Caches authors" "RESP"
        publicationService -> redis "Caches publications" "RESP"
        kafkaUi -> kafka "Reads and manages topics, consumer groups" "Kafka"
        kafkaUi -> debezium "Manages connectors" "HTTP"
        authorService -> keycloak "Fetches the token keys" "JWKS"
        publicationService -> keycloak "Fetches the token keys" "JWKS"
        authorService -> fluentBit "Traces, metrics; JSON logs (stdout)" "OTLP/HTTP"
        publicationService -> fluentBit "Traces, metrics; JSON logs (stdout)" "OTLP/HTTP"
        fluentBit -> lgtm "Forwards" "OTLP, Loki push"
        gateway -> lgtm "Traces, metrics" "OTLP/HTTP"

        # Components of author-service
        gateway -> authorControllers "Calls" "HTTP JSON"
        kafka -> publicationEventListener "publication.events" "Kafka" "Consume"
        kafka -> publicationReplyListener "publication.replies" "Kafka" "Consume"
        authorControllers -> authorUseCases "uses"
        publicationEventListener -> publicationSync "uses"
        publicationReplyListener -> publicationSync "uses"
        authorUseCases -> authorDomain "uses"
        publicationSync -> authorDomain "uses"
        authorUseCases -> authorPersistence "AuthorRepositoryPort"
        authorUseCases -> authorPublisher "AuthorEventPublisherPort"
        publicationSync -> authorPersistence "AuthorRepositoryPort"
        publicationSync -> authorPublisher "AuthorEventPublisherPort (replies)"
        authorPersistence -> authorDb "Reads/writes" "JDBC"
        authorPublisher -> authorDb "bm.outbox, bm.reply_outbox" "JDBC"
        authorRelay -> authorDb "bm.reply_outbox" "JDBC"
        authorRelay -> kafka "author.replies" "Kafka"

        # Components of publication-service
        gateway -> publicationControllers "Calls" "HTTP JSON"
        kafka -> authorEventListener "author.events" "Kafka" "Consume"
        kafka -> authorReplyListener "author.replies" "Kafka" "Consume"
        publicationControllers -> publicationUseCases "uses"
        authorEventListener -> authorSync "uses"
        authorReplyListener -> authorSync "uses"
        publicationUseCases -> publicationDomain "uses"
        authorSync -> publicationDomain "uses"
        publicationUseCases -> publicationPersistence "PublicationRepositoryPort"
        publicationUseCases -> publicationPublisher "PublicationEventPublisherPort"
        authorSync -> publicationPersistence "PublicationRepositoryPort"
        authorSync -> publicationPublisher "PublicationEventPublisherPort (replies)"
        publicationPersistence -> publicationDb "Reads/writes" "JDBC"
        publicationPublisher -> publicationDb "bm.outbox, bm.reply_outbox" "JDBC"
        publicationRelay -> publicationDb "bm.reply_outbox" "JDBC"
        publicationRelay -> kafka "publication.replies" "Kafka"
    }

    views {
        systemContext booksManager "c4-01-system-context" {
            title "System Context – Books Manager"
            include *
            include keycloakAdmin mail
            autoLayout tb
        }
        container booksManager "c4-02-containers" {
            title "Containers – Books Manager"
            include *
            include mail
            # implied by the listeners; the services' own relation to Kafka already says it
            exclude "kafka -> authorService"
            exclude "kafka -> publicationService"
            autoLayout tb
        }
        component authorService "c4-03-components-author-service" {
            title "Components – author-service"
            include gateway authorDb kafka debezium
            include "element.parent==authorService"
            autoLayout tb
        }
        component publicationService "c4-03-components-publication-service" {
            title "Components – publication-service"
            include gateway publicationDb kafka debezium
            include "element.parent==publicationService"
            autoLayout tb
        }

        properties {
            "c4plantuml.tags" "true"
        }

        styles {
            element "Element" {
                color #ffffff
            }
            element "Person" {
                shape Person
                background #08427b
            }
            element "Software System" {
                background #1168bd
            }
            element "Container" {
                background #2e75b6
            }
            element "Component" {
                background #85bbf0
                color #000000
            }
            element "Database" {
                shape Cylinder
            }
            element "Queue" {
                shape Pipe
            }
            element "Group" {
                color #444444
            }
            element "External" {
                background #6b6b6b
            }
        }
    }
}
