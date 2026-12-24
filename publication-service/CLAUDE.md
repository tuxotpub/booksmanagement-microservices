# publication-service (Kotlin)

Port 8082, catalog `/api/books`, admin `/api/admin/books`, DB `publication_db`. Saga over Kafka: changes via Debezium
(`publication.events`), replies via `OutboxRelay` (`publication.replies`), consumes `author.events` (`AuthorEventListener`) and `author.replies` (`AuthorReplyListener`).
Structural mirror of `author-service` (Java): same packages, class and function names. Apply a change to both
(skill `mirror-change`).

## Kotlin idioms

- Build config (`kotlin-maven-plugin`, version managed by Spring Boot) lives in the parent's `pluginManagement`.
  Sources are in `src/main/kotlin`/`src/test/kotlin` (set as `sourceDirectory`/`testSourceDirectory` in the pom).
- Compiler plugins: `spring` opens `@Component`/`@Transactional`/`@Configuration` classes for proxies. `jpa` adds
  no-arg constructors for entities. `all-open` opens `@Entity`/`@MappedSuperclass`/`@Embeddable`, because Hibernate's
  lazy proxies need non-final entities. Don't use `data class` for JPA entities, aggregate roots or domain entities.
  Data classes are for value objects (`Isbn`, `Isni`; not `value class`: it mangles the port methods' names), events and DTOs.
- The aggregate root `Publication` is an immutable plain `class`: `equals`/`hashCode` by ISBN only, `hasSameStateAs` compares
  every property (extend it, `requestedOver`, `withAuthors` and `toString` with a new one). It has no `copy`.
  `authors` isn't copied: never change a set after passing it in.
  `AuthorReference` (entity inside it: ISNI, copy of the details, `status`) is built the same way, equal by ISNI only;
  `status` is `PENDING` by default, so set `CONFIRMED` explicitly.
  Written by hand: Lombok (author-service) doesn't process Kotlin.
- `jackson-module-kotlin` (Jackson 3, `tools.jackson.module`) binds the data-class DTOs. Field-level annotations on DTO
  constructor properties need `@field:` (`@field:Valid`, `@field:NotNull`, `@field:JsonFormat`).
- Conversions are extension functions in the adapter that owns the outer type (`PublicationDto.toDomain()`,
  `Publication.toDto()`, `PublicationEntity.toDomain()`, `PublicationRow.toDomain(references)`, `PublicationEntity.updateFrom(publication)`).
- Single-result Spring Data finders return `T?` (author-service: `Optional<T>`).
- The main class is a top-level `main` function, so the boot jar's `Start-Class` is `…ApplicationKt`.
- Loggers: `private val log = LoggerFactory.getLogger(X::class.java)` in a `companion object`.

## Tests

- `Publication.equals` compares only the ISBN, so assert the state: `usingRecursiveComparison()` in AssertJ, `sameState(…)` as
  Mockito argument. `domain/TestPublications.kt` has `sameState` and the test-only `publicationOf(…)` and
  `Publication.copy(…)`. The same goes for `AuthorReference`: `usingRecursiveFieldByFieldElementComparator()` for a set of them,
  `sameState`/`sameStates` (`domain/TestAuthors.kt`) as argument.
- `mockito-kotlin` (`whenever`, `any()`, `argumentCaptor`). Plain Mockito's `any()` returns null and breaks Kotlin's non-null checks.
- `BaseEntity<Long>` is Java, so Kotlin sees `id` as a platform `Long`. Assign it to a `Long?` before asserting null
  (AssertJ's `assertThat(long)` unboxes it and throws an NPE).
- Use `assertThrows<…>` from JUnit's Kotlin API. Avoid AssertJ's `allSatisfy` with Kotlin lambdas (ambiguous overloads).
- `*ServiceIntegrationTest` hands author-service's messages to `AuthorEventListener`/`AuthorReplyListener.onMessage` and mocks `KafkaTemplate`
  (`@MockitoBean`) for the relay, like author-service's test.
