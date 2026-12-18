---
paths:
  - "**/domain/**"
  - "**/application/**"
  - "**/adapter/inbound/messaging/**"
  - "**/adapter/inbound/grpc/**"
  - "**/adapter/outbound/messaging/**"
  - "**/config/*Grpc*"
  - "**/config/Kafka*"
  - "**/config/OutboxRelay*"
  - "publication-grpc-api/**"
  - "debezium/**"
---

# Messaging and the reference saga

Both services write their saga messages to their own `bm.outbox` table in the business transaction, but deliver them differently:

- **publication → author: Debezium + Kafka.** Debezium publishes publication-service's outbox to `publication.events`.
  author-service's `PublicationEventListener` consumes it. publication-service has no Kafka client.
- **author → publication: gRPC.** author-service's `OutboxRelay` reads its own outbox and calls publication-service's
  gRPC server (`AuthorSync`, `publication-grpc-api`) through `PublicationGrpcClient` (deadline + circuit breaker +
  retry). The saga replies to author-service's changes are the **answers** of those calls, not messages.

```
author-service
domain/                          AuthorPublicationsChanged (diff event: added/removed ISBNs; `of(isni, before, after)`),
                                 PublicationAuthorsConfirmed/PublicationAuthorsRejected (saga replies), ReferenceStatus
application/port/outbound/       AuthorEventPublisherPort
application/port/inbound/        PublicationSyncUseCase  (applies the other service's events + saga confirmation/compensation)
application/service/             PublicationSyncService
adapter/outbound/messaging/      OutboxEventEntity/OutboxJpaRepository, AuthorOutboxEventPublisher (+ outbox payloads),
                                 OutboxRelay (delivers the outbox, applies the replies), PublicationGrpcClient
adapter/inbound/messaging/       PublicationEventListener (@KafkaListener, dispatches by eventType; wire messages of the other side)
config/                          PublicationGrpcClientConfig (stub, client, circuit breaker logging), OutboxRelayConfig (SchedulingConfigurer),
                                 KafkaErrorHandlingConfig

publication-service
domain/                          PublicationAuthorsChanged, AuthorPublicationsReply (answer to an author change), ReferenceStatus
application/port/inbound/        AuthorSyncUseCase (onAuthorPublicationsChanged returns the AuthorPublicationsReply)
application/service/             AuthorSyncService
adapter/outbound/messaging/      OutboxEventEntity/OutboxJpaRepository, PublicationOutboxEventPublisher (Debezium)
adapter/inbound/grpc/            AuthorSyncGrpcService (BindableService), CorrelationIdServerInterceptor
```

## gRPC contract (`publication-grpc-api`)

`src/main/proto/booksmanager/publication/v1/author_sync.proto`, service `AuthorSync`, Java package
`org.tuxotpub.booksmanager.grpc.publication.v1`. Only the `.proto` is hand-written: `io.github.ascopes:protobuf-maven-plugin`
downloads `protoc` + `protoc-gen-grpc-java` (native, glibc) and generates the Java messages and stubs at build time.
**Keep it backwards compatible** (new field numbers only).

## Outbox

- `*Service.save/update/deleteBy<key>` compute the reference diff and, if it is non-empty, publish it through the
  publisher port. The port is `@Transactional(propagation = MANDATORY)` (it must run in the business transaction) and
  inserts into `bm.outbox` with `saveAndFlush`.
- **publication-service deletes the row right away.** Debezium publishes the INSERT from the WAL and ignores the DELETE,
  so the table stays empty. **Keep the flush:** if Hibernate deletes an unflushed new entity, it skips the INSERT and
  nothing is published. Debezium (`debezium/publication-outbox-connector.json`, Outbox Event Router) routes rows to
  `<aggregatetype>.events` (`publication.events`). The key is `aggregateid` (an ISBN, never a database id), the header
  `eventType` = `type`, and the value is `payload` as-is (StringConverter). It uses `publication.autocreate.mode=all_tables`,
  so the publication keeps covering `bm.outbox` even if a migration drops and recreates it. publication-db runs with
  `wal_level=logical`. author-db doesn't need it.
- **author-service keeps the row until `OutboxRelay` has delivered it** (`seq` identity column = order). The relay
  (`config/OutboxRelayConfig`, scheduled (`SchedulingConfigurer`) every `booksmanager.outbox.relay.interval` (`OutboxRelayProperties`), only if
  `booksmanager.outbox.relay.enabled`, i.e. the `postgres` profile) takes the oldest 100 rows by `seq`. It calls
  publication-service once per row (`x-request-id` = `outbox-<row id>`, also the MDC `correlationId` on both sides) and
  deletes the row. For an `AuthorPublicationsChanged` it applies the answer (`onAuthorPublicationsConfirmed`/`onAuthorPublicationsRejected`)
  and deletes the row in one transaction. It **stops at the first row it can't deliver** (this keeps the order; the next
  run starts with that row). It drops (ERROR log with payload) only rows that can never succeed: an unparsable payload,
  an unknown type, `INVALID_ARGUMENT`. Delivery is at-least-once, so publication-service's RPCs must stay idempotent.
  There is one relay per database (several author-service instances would need a lock or a leader).
- author-service's outbox payloads (JSON) must stay readable by the next version's relay (rows can wait across a deployment).

## gRPC client resilience (`PublicationGrpcClient`, `config/PublicationGrpcClientConfig`, `resilience4j.*.instances.publication-service.*`)

- Annotation-based Resilience4j (`resilience4j-spring-boot4`, no Spring Cloud): `@Retry` + `@CircuitBreaker`
  (instance `publication-service`) on the `PublicationGrpcClient` class, so on every public method. They work only
  through the bean's AOP proxy: never call a public method from inside the class, and keep `call(...)` (deadline +
  request id) private and annotation-free.
- Retry ∘ CircuitBreaker ∘ deadline per attempt (Resilience4j's default aspect order, don't change the `*-aspect-order`s).
- Retry: `max-attempts` (includes the first call), `wait-duration`, exponential backoff (`exponential-backoff-multiplier`,
  `exponential-max-wait-duration`). Only transient statuses are retried (`retry-exception-predicate` =
  `GrpcTransientFailure`): `UNAVAILABLE`, `DEADLINE_EXCEEDED`, `ABORTED`, `RESOURCE_EXHAUSTED` (not `CallNotPermittedException`).
- Circuit breaker: count-based window, failure-rate threshold, open-state wait and half-open trial calls. It records only
  server-side failures (`record-failure-predicate` = `GrpcServerFailure`); other exceptions count as successes. State
  transitions are logged at WARN by a `RegistryEventConsumer<CircuitBreaker>` bean.
- The predicates are classes with a no-arg constructor (Resilience4j instantiates them from the property).
- No time limiter and no thread pool: calls stay on the caller's thread and the gRPC deadline
  (`booksmanager.grpc.publication.deadline`) is the timeout.
- No fallback method. A failed call throws the last `StatusRuntimeException` or `CallNotPermittedException`.
- Channel `spring.grpc.client.channel.publication-service.target` = `PUBLICATION_GRPC_TARGET` (default `static://localhost:9090`), plaintext.

## gRPC server (publication-service)

`spring-boot-starter-grpc-server`, Netty on `spring.grpc.server.port` = `GRPC_SERVER_PORT` (default 9090, not the
servlet port), with the health and reflection services on. `AuthorSyncGrpcService` maps errors to statuses with
client-safe descriptions: blank key → `INVALID_ARGUMENT`, `ConcurrencyFailureException` → `ABORTED` (the client
retries), anything else → `INTERNAL` (logged with stack). `config/SecurityConfig.grpcAuthorization` permits all calls.
The port is reachable only on the internal network (compose `bm-backend`, k8s NetworkPolicy from author-service only),
the same trust model as the Kafka topics: no Traefik route, no host port.

## Saga (choreography, pending state, compensation)

- References added by a client (create/update) are stored `PENDING` (`ReferenceStatus` in `domain/`, `status` column
  on `author_publication`/`publication_author` + `_aud`, `pendingPublicationIsbns`/`pendingAuthorIsnis` on the aggregate,
  a subset of the references). The service applies the client's aggregate with `requestedOver(current)`: new references
  are pending, kept ones keep their status, and the stored key is kept.
- The receiver of a `*Changed` links the added keys that exist (as CONFIRMED, also confirming its own pending
  reference). It replies `*Confirmed` for them and `*Rejected` for unknown ones. Unknown removals get no reply. The
  originator: `*Confirmed` → `confirm…`; `*Rejected` → `reject…` (removes only still-PENDING references).
- Pairs: `AuthorPublicationsChanged` (gRPC `ApplyAuthorPublicationsChanged`) → its answer `confirmed_publications`
  (details; `confirmed_isbns` still filled)/`rejected_isbns` (`AuthorPublicationsReply`). `PublicationAuthorsChanged`
  (Kafka) → `PublicationAuthorsConfirmed`/`PublicationAuthorsRejected`. These are domain classes in author-service,
  written to its outbox and delivered as gRPC `ConfirmPublicationAuthors`/`RejectPublicationAuthors` (key =
  publication ISBN; payload ISNIs, confirmations also the authors' details).
- The sync use case writes through the repository port **without publishing a `*Changed` event**, so events don't
  echo. Handling a reply publishes nothing. All steps are idempotent (at-least-once delivery).
- There is no correlation id and no timeout: replies rely on per-key ordering (the relay delivers in `seq` order). The
  Kafka listener dispatches on the `eventType` header.

## References are copies of the other side's details

- A reference is the public key plus a local, read-only copy of the referenced aggregate's details: author-service's
  `domain/Publication` (isbn, title, description, releaseDate, type; columns on `author_publication`),
  publication-service's `domain/Author` (isni, name, surname, email; columns on `publication_author`). References
  are unique by key in the aggregate (the first one wins).
- The client's details are taken only for a **new** (pending) reference. A kept one keeps the stored copy (`requestedOver`).
- The owner's details replace the copy when it confirms (`confirm…`) and whenever it changes them. Every `*Changed`
  event carries the originator's details and a `kept` key set (filled only when its details changed). The receiver
  refreshes those references (`refreshPublication`/`refreshAuthor`, status kept). An update without details (title or
  name null: legacy messages) keeps the stored copy.
- The proto's detail fields (`AuthorDetails author`, `kept_isbns`, `confirmed_publications`,
  `ConfirmPublicationAuthorsRequest.authors`) are optional for both sides. Empty strings stand for null, a missing
  `author` means ISNI only, and a missing `confirmed_publications` falls back to `confirmed_isbns`.
- The UIs take the details for new references from their lookups and show the references from the copy (no lookup
  on the detail pages). Null details → the UIs show the key.

## Kafka (author-service is the only consumer)

- Wire messages are each service's own records/data classes. Listeners ignore unknown fields and event types.
  Changing a payload means changing both services.
- **Listeners must throw on failure** (never swallow), otherwise nothing is retried or dead-lettered.
- Dead-letter topics: `config/KafkaErrorHandlingConfig` defines the `DefaultErrorHandler` bean (Boot wires it into the
  listener factory). A failing record is retried (`FixedBackOff`, `booksmanager.messaging.retry-interval`/`max-retries`,
  default 1 s × 2) and then published by a `DeadLetterPublishingRecoverer` to `<topic>.DLT` (partition -1 = by key) with
  the original key/value/headers + `kafka_dlt-*` headers. `JacksonException` is not retryable (it goes straight to the DLT).
  `publication.events.DLT` is declared as a `NewTopic` bean (`booksmanager.messaging.dead-letter.partitions`/`replicas`,
  default 3/1). Boot's `KafkaAdmin` creates it at start-up only with `spring.kafka.admin.auto-create=true` (`postgres`
  profile; off by default so tests and AOT training need no broker). **A DLT for a new topic needs its own bean.**
  Nothing consumes the DLTs (inspect and replay them manually).
