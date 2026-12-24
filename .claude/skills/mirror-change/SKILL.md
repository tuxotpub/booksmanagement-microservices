---
name: mirror-change
description: Port a change made in one service to its structural mirror (author-service in Java ⇄ publication-service in Kotlin), translating idioms (record/Lombok/MapStruct/Optional/Mockito ⇄ data class/extension functions/nullable/mockito-kotlin). Use after changing domain, application, adapter, config or test code in one service when the other has the counterpart.
argument-hint: "[file or description of the change]"
---

# Mirror a change to the other service

Change to mirror: $ARGUMENTS (if empty: `git diff` + `git status` of the service that changed).

1. Identify the changed files and their counterparts. Names map like this: `Author*` ⇄ `Publication*` (the aggregate),
   `PublicationReference` ⇄ `AuthorReference`, `isni` ⇄ `isbn`, `/api/authors` ⇄ `/api/books`,
   `PublicationSync*` ⇄ `AuthorSync*`. Some parts are intentionally asymmetric. Don't mirror them:
   - Messaging is symmetric now (both: Debezium outbox + reply outbox/`OutboxRelay` + Kafka listener + DLT config):
     mirror it, only the topic names and keys differ (`author.*` keyed by ISNI/replies by ISBN ⇄ the reverse).
   - MapStruct (`AuthorDtoMapper`/`AuthorEntityMapper`) ⇄ Kotlin extension functions (`*Mapper.kt`).
2. Translate idioms:

   | author-service (Java) | publication-service (Kotlin) |
   |---|---|
   | record + compact constructor (unmodifiable `LinkedHashSet`) | `data class` (non-entity), `Set` via `toSet()`/`LinkedHashSet` |
   | aggregate root / domain entity: `final class` with Lombok (`@Getter`, fluent `@Accessors`, `@EqualsAndHashCode` on the key, `@ToString`), `hasSameStateAs` | plain `class`, handwritten `equals`/`hashCode` by key and `toString`, `hasSameStateAs` |
   | `Author.builder().isni(…)….build()` (Lombok `@Builder`, private constructor) | constructor with named and default arguments, no builder |
   | `withX(...)` | `copy(x = ...)` (data classes; the aggregate has a test-only `copy`) |
   | `Optional<T>` + `orElseThrow` | `T?` + `?: throw` |
   | `@NotBlank String x` on record component | `@field:NotBlank val x: String` |
   | Lombok `@RequiredArgsConstructor`, `@Slf4j` | primary constructor, `companion object { private val log = LoggerFactory.getLogger(X::class.java) }` |
   | entity with Lombok `@Getter/@Setter` | plain `class` (all-open/jpa plugins), never `data class` |
   | Mockito `when`, `any()`, `ArgumentCaptor`, `doAnswer(..).when(m)` | mockito-kotlin `whenever`, `any()`, `argumentCaptor` |
   | `assertThrows(X.class, ...)` | `assertThrows<X> { ... }` |
3. Keep function and test names identical where the concept is the same (`save`, `findByIsni`/`findByIsbn`, `deleteBy<key>`, `update`).
4. Schema: each service has its own `V1__init_schema.sql`, edited in place (no new migration files). Use skill `flyway-migration`.
5. Build both: `./mvnw -pl author-service,publication-service -am verify`.
6. Optionally run the `service-parity-checker` agent on the result.
