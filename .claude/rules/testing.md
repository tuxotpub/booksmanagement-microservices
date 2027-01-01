---
paths:
  - "**/src/test/**"
  - "e2e-tests/**"
  - "load-tests/**"
---

# Tests

Per layer, mirroring the main packages:

- `domain/*Test`: plain unit tests of the domain model.
- `application/service/*ServiceTest`: Mockito, outbound port mocked.
- `adapter/inbound/web/*ControllerTest`: standalone `MockMvc`, use-case port mocked. Register both
  `*WebExceptionHandler` and `RestResponseExceptionHandler` as advice. Covers DTO⇄domain mapping and the problem
  responses (no internals leaked). Standalone MockMvc doesn't apply `application.properties` (e.g.
  `fail-on-unknown-properties`) or the correlation filter: test those in `*ServiceIntegrationTest`.
- `adapter/outbound/persistence/*EntityMapperTest`: plain unit tests of the merge logic (kept rows, back references).
- `adapter/inbound/messaging/PublicationEventListenerTest`, `PublicationReplyListenerTest` / `AuthorEventListenerTest`,
  `AuthorReplyListenerTest`: the listener with a real `JsonMapper`, use case mocked.
  Tests call the listener bean with a `ConsumerRecord` directly (listeners don't auto-start in tests).
- `config/KafkaErrorHandlingConfigTest` (both): retries, then dead-letters; unparsable payloads are dead-lettered at
  once. Uses a mocked `KafkaOperations` (`handleOne`).
- `adapter/outbound/messaging/OutboxRelayTest` (both): mocked `KafkaOperations` (completed/failed futures): topic, key,
  `eventType` header, order, stop at the first unacknowledged send, poison rows dropped. Tests call
  `OutboxRelay.relayPending()` directly.
- `config/SeedDataScriptTest`: Flyway + `data.sql`, then a restart (the script inserts nothing) against a fresh in-memory H2.
- `adapter/inbound/web/*ControllerTestIT`: one per controller, `@SpringBootTest(webEnvironment = RANDOM_PORT)` +
  `@AutoConfigureRestTestClient`, called over HTTP with `RestTestClient` (not MockMvc) against the seeded H2, with the real
  security chain, correlation filter and Jackson settings. Covers every endpoint, its validation/problem responses and 401/403.
  `jwt()` post-processors don't work over HTTP, so the classes `@Import(TestTokens.Config)`: its `JwtDecoder` bean
  (`LIBRARIAN`/`READER` bearer tokens → Keycloak-like JWTs, anything else invalid) makes Boot's decoders back off
  (`@ConditionalOnMissingBean`). A `@MockitoBean JwtDecoder` fails because there are three candidate beans. `TestTokens`
  also has the JSON path assertion helpers. Run by **failsafe** (`integration-test`/`verify`, not `test`; the root
  `pluginManagement` sets `classesDirectory` so it tests the classes, not the repackaged jar). They use their own keys
  (author ISNIs `991…`, ISBNs `admin-it-…`) and delete them again.
  Run one: `./mvnw -pl author-service -am verify -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false -Dit.test=AuthorAdminControllerTestIT`.
- `*ServiceIntegrationTest`: `@SpringBootTest` + `MockMvc` against H2 seeded by `data.sql`, including Envers audit row
  counts. Outbox payloads are captured with `@MockitoSpyBean OutboxJpaRepository`/`ReplyOutboxJpaRepository`
  (`saveAndFlush` calls), because the rows are deleted (changes: in the same transaction; replies: by the relay). The
  other side's events and replies are handed to the listener bean directly (`ConsumerRecord` with the `eventType`
  header); `KafkaTemplate` is a `@MockitoBean` (sends acknowledged, or failed futures) and the relay runs explicitly. Assertions depend on the seed data. Mutating tests use fresh rows with their own
  ISNIs/ISBNs (`isni(n)` builds test ISNIs) so the seed data stays intact.
- `HexagonalArchitectureTest` (root package of each service, ArchUnit on the main classes): onion rule (adapters never
  depend on each other, `config` exempt as the composition root), adapters use ports and never `application.service`,
  ports are interfaces, `domain` depends only on the JDK (and, in Java, Lombok), `application` only on the domain, common's `paging`, Spring's
  `@Service`/`@Transactional` and SLF4J. The Kotlin copy also allows `kotlin..`/`org.jetbrains.annotations..`. A new
  adapter package needs its own `.adapter(...)` line in both tests.
- Reference fixtures: `domain/TestPublications.publication(isbn)` (author-service) and `domain/TestAuthors.kt`
  `author(isni)` (publication-service) build references with details derived from the key. Seed authors 1–5 have the
  ISNIs `00000001210000{16,24,32,40,59}`.
- Language-specific test idioms: `author-service/CLAUDE.md` (Mockito) and `publication-service/CLAUDE.md` (mockito-kotlin).

## End-to-end (`e2e-tests/`, Java, no main code)

- Only in the reactor with the `e2e` profile (root pom), so the default build and the service Dockerfiles (`-pl <service> -am`) don't see it.
- `BooksManagementIT` (failsafe, `*IT`) is a `@SpringBootTest(webEnvironment = NONE)` on `E2eTestConfiguration`. There is
  no application, only `Playwright`/`Browser` beans, `E2eProperties` (`e2e.*`) and `BooksApi` = a `RestClient` on
  `e2e.api-url` (default `http://localhost:4200/api`) for set-up, checks and clean-up. `e2e.base-url` = the UI under
  test, default the Angular SPA on `http://localhost:4400` (MFE :4300).
- `spring-boot-docker-compose` builds and starts the stack before the tests' beans (`spring.docker.compose.*` in its
  `application.properties`, start-only; `docker-compose.e2e.yaml` waits for `connect-init`). A new service the tests need
  goes into `start.arguments`. Other targets are Spring profiles
  (`application-kind.properties`, `application-staging.properties` with `E2E_STAGING_HOST`), which turn it off.
- It needs the compose stack (Kafka, Debezium and both outbox relays for the saga test). Each test gets its own
  `BrowserContext`, uses a random suffix for names/emails/ISBNs, deletes what it created, and writes a trace to
  `target/playwright-traces`.
- Selectors are roles, labels and texts of the Angular templates (`getByLabel(..., exact)`: "Name" would also match
  "Surname"). **Changing labels, headings or the `ul.references`/`.status` markup of the detail pages means updating the test.**
- Poll with Awaitility `pollInSameThread()` (Playwright objects are not thread-safe).

## Load tests (`load-tests/`, Java, Gatling)

- Only in the reactor with the `load` profile, run with `gatling:test` (bound to no phase). It starts nothing: the stack must run, with
  `API_RATE_LIMIT=0`, because all load comes from one IP.
- One `*Simulation` per scenario, settings in `LoadSettings` (`load.*` system properties), pass/fail as `slos` (`assertions` is deprecated).
- Gatling's Netty and Jackson versions are pinned in the module's pom (Spring Boot's BOM would replace them): **align them when
  bumping `gatling.version`**.
