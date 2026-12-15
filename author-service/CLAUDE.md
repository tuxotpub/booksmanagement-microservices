# author-service (Java)

Port 8081, catalog `/api/authors`, admin `/api/admin/authors`, DB `author_db`. gRPC **client** of
publication-service (`PublicationGrpcClient`, `OutboxRelay`) and the only **Kafka consumer** (`PublicationEventListener`).
Structural mirror of `publication-service` (Kotlin): same packages, class and function names. Apply a change to
both (skill `mirror-change`).

Build: default `src/main/java`/`src/test/java`, `maven-compiler-plugin` with `-parameters` and the Lombok
annotation processor from the parent's `pluginManagement`, then `mapstruct-processor`.

## Java idioms

- Domain models, events, DTOs, wire/outbox payloads and Spring Data projections are **records** (`Author`,
  `AuthorDto`, `AuthorRow`, `…Message`). A record holding a set copies it in the compact constructor into an
  unmodifiable `LinkedHashSet`, which keeps the order while equality ignores it. `Author` has `with…` methods instead
  of Kotlin's `copy`. Missing JSON lists become empty lists in the compact constructor.
- Bean Validation annotations go directly on the record components (`@NotBlank @Size(max = AuthorDto.MAX_LENGTH) String isni`).
  Hibernate Validator checks them on the fields only (record accessors aren't JavaBeans getters), so there are no duplicate violations.
- Entities are plain classes with Lombok `@Getter`/`@Setter` (+ `@NoArgsConstructor` where there is another
  constructor). Loggers are Lombok `@Slf4j`. Beans get their dependencies through `@RequiredArgsConstructor`
  (`private final` fields). The field declaration order is the parameter order, and tests that call `new …(…)` rely on it.
  Write the constructor out only when it does more than assign (e.g. `PublicationGrpcClient`) or, in entities, takes
  a subset of the fields (`@AllArgsConstructor` would expose `id`/`seq`). Static-only classes are `final` with
  `@NoArgsConstructor(access = AccessLevel.PRIVATE)`. `lombok.config` copies `@Qualifier`/`@Value` from fields onto
  the generated constructor parameters.
- The repository port returns `Optional<Author>` for single results (Spring Data finders `Optional<AuthorRow>`). The use
  cases throw the not-found exception with `orElseThrow`.
- Other conversions are static (`…Message.of(event)`). Shared config helpers are static methods of their config class
  (`PublicationGrpcClientConfig.publicationCircuitBreakerConfig`/`publicationRetryPolicy`/`isServerFailure`,
  `KafkaErrorHandlingConfig.deadLetterErrorHandler`/`deadLetterDestination`).

## MapStruct

DTO ⇄ domain and entity ⇄ domain conversions are MapStruct mappers: `AuthorDtoMapper`, `AuthorEntityMapper`. They are
`@Mapper` interfaces that generate `…Impl` Spring beans, injected into the controllers and `AuthorPersistenceAdapter`.
Tests use `new …MapperImpl()` / `@Spy`.

- Compiler options (`pom.xml`): `defaultComponentModel=spring`, constructor injection, `unmappedTargetPolicy=ERROR`.
  The version is `mapstruct.version` in the root `dependencyManagement`.
- MapStruct builds records through the canonical constructor. It would treat `Author`'s one-argument methods that
  return `Author` (`withId`, `removePublication`, …) as fluent setters, so every method that creates an `Author`
  carries `@IgnoreAuthorMethods` (`adapter/mapping`, a composed `@Mapping(ignore)` shared by both adapters). A new such
  method → compile error: add it there.
- Scalars map by name. Custom steps are `default` methods with `@Named`: `AuthorDtoMapper` has `trim`,
  `publications`, `publicationRefs`. `AuthorEntityMapper` has `entityPublications`/`pendingEntityIsbns`,
  `rowPublications`/`pendingRowIsbns`.
- `AuthorEntityMapper.updateFrom` is a `@MappingTarget` update (id and audit columns ignored). Its `@AfterMapping`
  `mergePublications` does the reference merge (see `.claude/rules/persistence.md`).

## Tests

Plain Mockito (`when`, `any()`, `ArgumentCaptor`). To stub a method of a mock that already has an answer, use
`doThrow`/`doAnswer(…).when(mock)`: `when(mock.call(any()))` would run the existing answer with null arguments.
