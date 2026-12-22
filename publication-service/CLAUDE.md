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
  lazy proxies need non-final entities. Don't use `data class` for JPA entities. Data classes are fine for domain
  models and DTOs.
- `jackson-module-kotlin` (Jackson 3, `tools.jackson.module`) binds the data-class DTOs. Field-level annotations on DTO
  constructor properties need `@field:` (`@field:Valid`, `@field:NotNull`, `@field:JsonFormat`).
- Conversions are extension functions in the adapter that owns the outer type (`PublicationDto.toDomain()`,
  `Publication.toDto()`, `PublicationEntity.toDomain()`, `PublicationRow.toDomain(references)`, `PublicationEntity.updateFrom(publication)`).
- Single-result Spring Data finders return `T?` (author-service: `Optional<T>`).
- The main class is a top-level `main` function, so the boot jar's `Start-Class` is `…ApplicationKt`.
- Loggers: `private val log = LoggerFactory.getLogger(X::class.java)` in a `companion object`.

## Tests

- `mockito-kotlin` (`whenever`, `any()`, `argumentCaptor`). Plain Mockito's `any()` returns null and breaks Kotlin's non-null checks.
- `BaseEntity<Long>` is Java, so Kotlin sees `id` as a platform `Long`. Assign it to a `Long?` before asserting null
  (AssertJ's `assertThat(long)` unboxes it and throws an NPE).
- Use `assertThrows<…>` from JUnit's Kotlin API. Avoid AssertJ's `allSatisfy` with Kotlin lambdas (ambiguous overloads).
- `*ServiceIntegrationTest` hands author-service's messages to `AuthorEventListener`/`AuthorReplyListener.onMessage` and mocks `KafkaTemplate`
  (`@MockitoBean`) for the relay, like author-service's test.
