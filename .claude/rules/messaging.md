---
paths:
  - "**/domain/**"
  - "**/application/**"
  - "**/adapter/inbound/messaging/**"
  - "**/adapter/outbound/messaging/**"
  - "**/config/Kafka*"
  - "**/config/OutboxRelay*"
  - "debezium/**"
---

# Messaging and the reference saga

The saga runs over **Kafka in both directions** (no gRPC). Each service has **two outbox tables**, both written in the
business transaction, and delivered differently:

| | changes (`*Changed`) | saga replies (`*Confirmed`/`*Rejected`) |
|---|---|---|
| table | `bm.outbox` | `bm.reply_outbox` |
| delivery | **Debezium** (Outbox Event Router reads the WAL) | the service's own **`OutboxRelay`** (Kafka producer, no Debezium) |
| author-service writes | `author.events`, key = ISNI | `author.replies`, key = the publication's **ISBN** |
| publication-service writes | `publication.events`, key = ISBN | `publication.replies`, key = the author's **ISNI** |

- `AuthorAdminController` change: author → `bm.outbox` → Debezium → `author.events` → publication-service's
  `AuthorEventListener`; its reply: publication → `bm.reply_outbox` → `OutboxRelay` → `publication.replies` →
  author-service's `PublicationReplyListener`.
- `PublicationAdminController` change: the mirror image (`publication.events` → `PublicationEventListener`; reply on
  `author.replies` → `AuthorReplyListener`).

```
both services (author-service / publication-service)
domain/                          *Changed (diff event: added/removed/kept keys; `of(before, after)`), the other side's
                                 *Confirmed/*Rejected (this service's saga replies), ReferenceStatus
application/port/outbound/       AuthorEventPublisherPort / PublicationEventPublisherPort (changes + replies)
application/port/inbound/        PublicationSyncUseCase / AuthorSyncUseCase (applies the other service's changes + saga confirmation/compensation)
application/service/             PublicationSyncService / AuthorSyncService
adapter/outbound/messaging/      OutboxEventEntity/OutboxJpaRepository (Debezium), ReplyOutboxEventEntity/ReplyOutboxJpaRepository,
                                 AuthorOutboxEventPublisher / PublicationOutboxEventPublisher (+ wire payloads), OutboxRelay (loop) + OutboxRowSender
                                 (one row per transaction) + OutboxRowDelivery (send + delete the locked row)
adapter/inbound/messaging/       PublicationEventListener / AuthorEventListener (@KafkaListener on <other>.events),
                                 PublicationReplyListener / AuthorReplyListener (on <other>.replies), EventRecords (shared:
                                 eventType, correlation id); wire messages of the other side
config/                          OutboxRelayConfig (relay bean + nested Scheduling, @Scheduled), OutboxRelayProperties,
                                 KafkaErrorHandlingConfig, MessagingProperties
```

## Outbox

- `*Service.save/update/deleteBy<key>` compute the reference diff and, if it is non-empty, publish it through the
  publisher port. The sync use case publishes the replies through the same port. The port is
  `@Transactional(propagation = MANDATORY)` (it must run in the business transaction) and inserts with `saveAndFlush`.
- **Changes: `bm.outbox`, the row is deleted right away.** Debezium publishes the INSERT from the WAL and ignores the
  DELETE, so the table stays empty. **Keep the flush:** if Hibernate deletes an unflushed new entity, it skips the
  INSERT and nothing is published. Debezium (`debezium/<service>-outbox-connector.json`, Outbox Event Router) routes
  rows to `<aggregatetype>.events` (`author.events`, `publication.events`). The key is `aggregateid` (a public key,
  never a database id), the header `eventType` = `type`, and the value is `payload` as-is (StringConverter). It uses
  `publication.autocreate.mode=all_tables`, so the publication keeps covering `bm.outbox` even if a migration drops and
  recreates it. Both databases run with `wal_level=logical`.
- **Replies: `bm.reply_outbox`, the row stays until `OutboxRelay` has delivered it** (`seq` identity column = order).
  The relay (`config/OutboxRelayConfig.Scheduling`, every `booksmanager.outbox.relay.interval`, only if
  `booksmanager.outbox.relay.enabled`, off in tests) takes up to 100 rows, oldest `seq` first, and sends each with Boot's
  `KafkaTemplate` to `<service>.replies`, in the same record layout as Debezium (key `aggregateid`, header `eventType`,
  value `payload`). It waits for the acknowledgement (`booksmanager.outbox.relay.send-timeout`) and then deletes the row.
  It **stops at the first row it can't deliver** (keeps the order; the next run starts with that row). It drops (ERROR
  log with payload) only rows that can never succeed: `RecordTooLargeException`, `InvalidTopicException`. The producer
  is idempotent with `acks=all`. Delivery is at-least-once (a timed-out send may still arrive), so reply handling must
  stay idempotent. Every instance runs a relay (both services have 3 replicas, on Kubernetes up to 6): each row is sent and deleted in one
  transaction that locks it (`OutboxRowSender`, a separate `@Transactional` bean because self-invocation bypasses the
  proxy; `findFirstByOrderBySeqAsc`, `PESSIMISTIC_WRITE`), so the instances take turns. **Never use
  `SKIP LOCKED` there** (rows would overtake each other), and keep the producer's `delivery.timeout.ms` below `send-timeout`
  (no late send after another instance took over). MDC `correlationId` =
  `outbox-<row id>` (`@CorrelationId` on `OutboxRowDelivery`, which runs in the sender's transaction); `KafkaTemplate` observation adds the trace context to the record.
- Reply payloads must stay readable by the next version (rows can wait across a deployment).

## Saga (choreography, pending state, compensation)

- References added by a client (create/update) are stored `PENDING` (`ReferenceStatus` in `domain/`, `status` column
  on `author_publication`/`publication_author` + `_aud`, `status` of the reference in the aggregate). New references are
  pending by default. An update applies the client's aggregate over the stored one with `requestedOver(current)`: new
  references are pending, kept ones keep their status, and the stored key is kept.
- The receiver of a `*Changed` links the added keys that exist (as CONFIRMED, also confirming its own pending
  reference). It replies `*Confirmed` for them and `*Rejected` for unknown ones. Unknown removals get no reply. The
  originator: `*Confirmed` → `confirm…`; `*Rejected` → `reject…` (only still-PENDING references become `REJECTED`).
- A `REJECTED` reference stays until a client removes it or the other side links it (→ CONFIRMED). It links nothing: it
  doesn't keep an aggregate that loses its last linked reference (`hasLinkedPublications`/`hasLinkedAuthors`), and
  publication-service's `findByAuthorIsni` leaves it out.
- Pairs, each reply written to the receiver's `bm.reply_outbox` in the transaction that applies the change, so the
  two halves mirror each other:
  - `AuthorPublicationsChanged` (`author.events`, key ISNI; payload `{isni, name, surname, email, addedIsbns,
    removedIsbns, keptIsbns}`) → `AuthorPublicationsConfirmed`/`AuthorPublicationsRejected`: domain classes in
    publication-service, sent to `publication.replies` (key = author ISNI; payload `{isni, confirmedIsbns,
    publications:[details]}` / `{isni, rejectedIsbns}`) and applied by author-service's `PublicationReplyListener`.
  - `PublicationAuthorsChanged` (`publication.events`, key ISBN) → `PublicationAuthorsConfirmed`/`PublicationAuthorsRejected`:
    domain classes in author-service, sent to `author.replies` (key = publication ISBN; payload `{isbn, confirmedIsnis,
    authors:[details]}` / `{isbn, rejectedIsnis}`) and applied by publication-service's `AuthorReplyListener`.
- The sync use case writes through the repository port **without publishing a `*Changed` event**, so events don't
  echo. Handling a reply publishes nothing. All steps are idempotent (at-least-once delivery).
- There is no correlation id and no timeout: replies rely on per-key ordering (the relay sends in `seq` order, Kafka
  keeps the order per key/partition). Changes and replies travel on different topics, so their relative order is not
  guaranteed: every step tolerates that (a late confirmation of a removed reference changes nothing). The Kafka
  listeners dispatch on the `eventType` header.

## References are copies of the other side's details

- A reference is an entity inside the aggregate: the public key, a local, read-only copy of the referenced aggregate's details
  and the saga `status`. author-service's `domain/PublicationReference` (isbn, title, description, releaseDate, type; columns on `author_publication`),
  publication-service's `domain/AuthorReference` (isni, name, surname, email; columns on `publication_author`). References
  are equal by key, so the aggregate's set holds each only once.
- The client's details are taken only for a **new** (pending) reference. A kept one keeps the stored copy (`requestedOver`).
- The owner's details replace the copy when it confirms (`confirm…`) and whenever it changes them. Every `*Changed`
  event carries the originator's details and a `kept` key set (filled only when its details changed). The receiver
  refreshes those references (`refreshPublication`/`refreshAuthor`, status kept). An update without details (title or
  name null: legacy messages) keeps the stored copy.
- The detail fields of the wire messages are optional for both sides (null = unknown, keeps the stored copy). In a
  `*Confirmed` reply, a key in `confirmedIsbns`/`confirmedIsnis` without an entry in `publications`/`authors` stands
  for itself alone.
- The UIs take the details for new references from their lookups and show the references from the copy (no lookup
  on the detail pages). Null details → the UIs show the key.

## Kafka (both services consume and produce)

- Two consumers per service, one for the other side's `.events` and one for its `.replies`, each with its own group:
  `<spring.kafka.consumer.group-id>-events` / `-replies` (e.g. `author-service-events`), so they don't rebalance or block
  each other.
- Wire messages are each service's own records/data classes. Listeners ignore unknown fields and event types
  (`@JsonIgnoreProperties(ignoreUnknown = true)`: the global `fail-on-unknown-properties=true` would reject them).
  Changing a payload means changing both services.
- **Listeners must throw on failure** (never swallow), otherwise nothing is retried or dead-lettered.
- Dead-letter topics: `config/KafkaErrorHandlingConfig` defines the `DefaultErrorHandler` bean (Boot wires it into the
  listener factory). A failing record is retried (`FixedBackOff`, `booksmanager.messaging.retry-interval`/`max-retries`,
  default 1 s × 2) and then published by a `DeadLetterPublishingRecoverer` to `<topic>.DLT` (partition -1 = by key) with
  the original key/value/headers + `kafka_dlt-*` headers. `JacksonException` is not retryable (it goes straight to the DLT).
  Each consumed topic's DLT is a `NewTopic` bean (author-service: `publication.events.DLT`, `publication.replies.DLT`;
  publication-service: `author.events.DLT`, `author.replies.DLT`; `booksmanager.messaging.dead-letter.partitions`/`replicas`,
  default 6/3). Boot's `KafkaAdmin` creates them at start-up with `spring.kafka.admin.auto-create=true` (off in tests
  and the AOT training run, which have no broker). **A DLT for a new topic needs its own bean.**
  Nothing consumes the DLTs (inspect and replay them manually).
