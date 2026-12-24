# author-service (Java)

Port 8081, catalog `/api/authors`, admin `/api/admin/authors`, DB `author_db`. Saga over Kafka: changes via Debezium
(`author.events`), replies via `OutboxRelay` (`author.replies`), consumes `publication.events` (`PublicationEventListener`) and `publication.replies` (`PublicationReplyListener`).
Structural mirror of `publication-service` (Kotlin): same packages, class and function names. Apply a change to
both (skill `mirror-change`).

Build: default `src/main/java`/`src/test/java`, `maven-compiler-plugin` with `-parameters` and the Lombok
annotation processor from the parent's `pluginManagement`, then `mapstruct-processor` and `lombok-mapstruct-binding`.

## Java idioms

- The aggregate root `Author` is an immutable **final class**, like any further aggregate or entity in `domain`. Lombok is the only library
  allowed in `domain`: `@Getter` + `@Accessors(fluent = true)` (accessors without `get`: `isni()`),
  `@EqualsAndHashCode(onlyExplicitlyIncluded = true)` with `@EqualsAndHashCode.Include` on the ISNI only, `@ToString`,
  `@Builder` + `@AllArgsConstructor(access = PRIVATE)`, so `Author.builder()….build()` is the only way to create one from outside.
  `publications` is empty by default (`@Builder.Default`) and **not copied**: pass a set that nobody changes afterwards, and never
  change the one the accessor returns. No `toBuilder` (it would let callers change any field, even the ISNI), no `@Setter`/`@Data`. The compiler doesn't
  notice a forgotten builder field. `Author`'s constructor doesn't repeat the ISNI check: the DTO (`@NotBlank`) and `Isni` do it. Written by hand: `hasSameStateAs` (compares every
  field); extend it with a new field.
- `PublicationReference` (entity inside `Author`: ISBN, copy of the details, `status`) is built the same way; `status` is `PENDING` by default,
  so set `CONFIRMED` explicitly. Being equal by ISBN, a
  set holds a publication only once, and `publications.equals(…)` misses changed details or status: use `hasSameStateAs`.
- Value objects (`Isni`, `Isbn`), events, DTOs, wire/outbox payloads and Spring Data projections are **records**
  (`AuthorDto`, `AuthorRow`, `…Message`). A record holding a set copies it in the compact constructor into an
  unmodifiable `LinkedHashSet`, which keeps the order while equality ignores it. `Author` has `with…` methods instead
  of Kotlin's `copy`. Missing JSON lists become empty lists in the compact constructor.
- Bean Validation annotations go directly on the record components (`@NotBlank @Size(max = AuthorDto.MAX_LENGTH) String isni`).
  Hibernate Validator checks them on the fields only (record accessors aren't JavaBeans getters), so there are no duplicate violations.
- Entities are plain classes with Lombok `@Getter`/`@Setter` (+ `@NoArgsConstructor` where there is another
  constructor). Loggers are Lombok `@Slf4j`. Beans get their dependencies through `@RequiredArgsConstructor`
  (`private final` fields). The field declaration order is the parameter order, and tests that call `new …(…)` rely on it.
  Write the constructor out only when it does more than assign (e.g. `OutboxRelay`) or, in entities, takes
  a subset of the fields (`@AllArgsConstructor` would expose `id`/`seq`). Static-only classes are `final` with
  `@NoArgsConstructor(access = AccessLevel.PRIVATE)`. `lombok.config` copies `@Qualifier`/`@Value` from fields onto
  the generated constructor parameters.
- The repository port returns `Optional<Author>` for single results (Spring Data finders `Optional<AuthorRow>`). The use
  cases throw the not-found exception with `orElseThrow`.
- Other conversions are static (`…Message.of(event)`). Shared config helpers are static methods of their config class
  (`KafkaErrorHandlingConfig.deadLetterErrorHandler`/`deadLetterDestination`).

## MapStruct

DTO ⇄ domain and entity ⇄ domain conversions are MapStruct mappers: `AuthorDtoMapper`, `AuthorEntityMapper`. They are
`@Mapper` interfaces that generate `…Impl` Spring beans, injected into the controllers and `AuthorPersistenceAdapter`.
Tests use `new …MapperImpl()` / `@Spy`.

- Compiler options (`pom.xml`): `defaultComponentModel=spring`, constructor injection, `unmappedTargetPolicy=ERROR`.
  The version is `mapstruct.version` in the root `dependencyManagement`.
- MapStruct finds no properties to read in `Author` (no `get` prefix): mappings *from* it (`toDto`, `updateFrom`) name each
  scalar with `expression = "java(author.isni().value())"`. `String` → `Isni` is the mappers' `default Isni isni(String)`.
- MapStruct builds records through the canonical constructor and `Author` through its Lombok builder (target properties =
  builder methods). `lombok-mapstruct-binding` on the processor path makes MapStruct wait for Lombok's generated code.
- Other scalars map by name. Custom steps are `default` methods with `@Named`: `AuthorDtoMapper` has `trim`,
  `publications`, `publicationRefs`. `AuthorEntityMapper` has `entityPublications` and `rowPublications`.
- `AuthorEntityMapper.updateFrom` is a `@MappingTarget` update (id and audit columns ignored). Its `@AfterMapping`
  `mergePublications` does the reference merge (see `.claude/rules/persistence.md`).

## Tests

`Author.equals` compares only the ISNI, so assert the state: `usingRecursiveComparison()` in AssertJ, `TestAuthors.sameState(…)`
as Mockito argument (`verify(repository).save(sameState(expected))`). The same goes for `PublicationReference`:
`usingRecursiveFieldByFieldElementComparator()` for a set of them, `TestPublications.sameState`/`sameStates` as argument.

Plain Mockito (`when`, `any()`, `ArgumentCaptor`). To stub a method of a mock that already has an answer, use
`doThrow`/`doAnswer(…).when(mock)`: `when(mock.call(any()))` would run the existing answer with null arguments.
