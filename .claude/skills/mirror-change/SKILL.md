---
name: mirror-change
description: Port a change made in one service to its structural mirror (author-service in Java ⇄ publication-service in Kotlin), translating idioms (record/Lombok/MapStruct/Optional/Mockito ⇄ data class/extension functions/nullable/mockito-kotlin). Use after changing domain, application, adapter, config or test code in one service when the other has the counterpart.
argument-hint: "[file or description of the change]"
---

# Mirror a change to the other service

Change to mirror: $ARGUMENTS (if empty: `git diff` + `git status` of the service that changed).

1. Identify the changed files and their counterparts. Names map like this: `Author*` ⇄ `Publication*` (the aggregate),
   `Publication` (reference) ⇄ `Author` (reference), `isni` ⇄ `isbn`, `/api/authors` ⇄ `/api/books`,
   `PublicationSync*` ⇄ `AuthorSync*`. Some parts are intentionally asymmetric. Don't mirror them:
   - Messaging transport: author-service = Kafka consumer + `OutboxRelay` + `PublicationGrpcClient` (+ DLT config);
     publication-service = Debezium outbox (row deleted right away) + `AuthorSyncGrpcService`/`CorrelationIdServerInterceptor`.
   - MapStruct (`AuthorDtoMapper`/`AuthorEntityMapper`, `IgnoreAuthorMethods`) ⇄ Kotlin extension functions (`*Mapper.kt`).
2. Translate idioms:

   | author-service (Java) | publication-service (Kotlin) |
   |---|---|
   | record + compact constructor (unmodifiable `LinkedHashSet`) | `data class` (non-entity), `Set` via `toSet()`/`LinkedHashSet` |
   | `withX(...)` | `copy(x = ...)` |
   | `Optional<T>` + `orElseThrow` | `T?` + `?: throw` |
   | `@NotBlank String x` on record component | `@field:NotBlank val x: String` |
   | Lombok `@RequiredArgsConstructor`, `@Slf4j` | primary constructor, `companion object { private val log = LoggerFactory.getLogger(X::class.java) }` |
   | entity with Lombok `@Getter/@Setter` | plain `class` (all-open/jpa plugins), never `data class` |
   | Mockito `when`, `any()`, `ArgumentCaptor`, `doAnswer(..).when(m)` | mockito-kotlin `whenever`, `any()`, `argumentCaptor` |
   | `assertThrows(X.class, ...)` | `assertThrows<X> { ... }` |
3. Keep function and test names identical where the concept is the same (`save`, `findByIsni`/`findByIsbn`, `deleteBy<key>`, `update`).
4. Migrations: the services have their own numbering (author V<n>, publication V<m>). Use skill `flyway-migration`.
5. Build both: `./mvnw -pl author-service,publication-service -am verify`.
6. Optionally run the `service-parity-checker` agent on the result.
