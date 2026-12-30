---
paths:
  - "**/adapter/outbound/persistence/**"
  - "**/db/migration/**"
  - "**/resources/data.sql"
  - "**/resources/application*.properties"
  - "**/resources/application*.yaml"
  - "**/resources/application*.yml"
---

# Persistence

## Flyway, H2, PostgreSQL

- The schema is owned by **Flyway** migrations in `src/main/resources/db/migration` (`ddl-auto=none`).
  **Until the product is productive, `V1__init_schema.sql` is the only migration: every schema change edits it in place,
  never add a `V2__…` file** (a PreToolUse hook blocks it). Skill `flyway-migration`.
- After a V1 change, databases that ran the old V1 fail checksum validation on start and must be recreated:
  `docker compose down -v` (deletes all data of the stack; Kafka's volumes hold Debezium's offsets of the old databases).
- Once the product is productive (the user decides): V1 is frozen, changes go in new `V<n>__<description>.sql` files, and
  `PRODUCTIVE = True` in `.claude/hooks/protect-migrations.py` makes the hook protect applied migrations instead.
- `spring.flyway.schemas=bm,bm_aud` (Flyway creates both; history table `bm.flyway_schema_history`). H2 runs with
  `DATABASE_TO_LOWER=TRUE` so unquoted names are lower case like PostgreSQL (Flyway quotes the schema names; without
  it H2 would get both `"bm"` and `BM`). **Migrations must run on both H2 and PostgreSQL.**
- Hibernate Envers is enabled. Audit tables live in `bm_aud` and must be created and altered by hand in a migration
  (`<table>_aud`, plus `revinfo`). The `bm.outbox` table is not audited.
- Environments `dev`, `stage`, `prod` (Spring profiles) all use PostgreSQL from `DATASOURCE_URL`/`DATASOURCE_USERNAME`/
  `DATASOURCE_PASSWORD` (defaults for localhost in `dev` only). In-memory H2 only in tests: profile `test`
  (`src/test/resources/application-test.properties`, activated by `src/test/resources/config/application.properties`).
  No H2 console.
- `spring.jackson.deserialization.fail-on-unknown-properties=true`: unknown JSON fields are rejected with 400.
- Kafka listeners, `spring.kafka.admin.auto-create`, the outbox relay and OTLP export are on in `application.properties`
  (every environment) and off in the `test` profile. Seed data (`spring.sql.init.mode=always`) only in `dev` and `test`.

## Seed data

`data.sql` (local evaluation only) is not a migration. Boot's SQL init runs it on every start
(`spring.sql.init.mode=always`, ordered after Flyway), so it must stay idempotent:
`insert … select … where not exists (select 1 from <table>)`, child rows joined by natural key (email/ISBN), runnable
on H2 and PostgreSQL (typed literals like `date '…'`), and safe when several replicas start at once on an empty database
(`on conflict do nothing`; the tests' H2 URLs have `MODE=PostgreSQL` for it). Turn it off with `SPRING_SQL_INIT_MODE=never`. Seed authors 1–5
have the ISNIs `00000001210000{16,24,32,40,59}`. Tested by `config/SeedDataScriptTest`.

## Entities, projections, merge

- Spring Data repositories use **derived queries returning projections**, with no `@Query`/`@EntityGraph`. Finders return
  `AuthorRow`/`PublicationRow` (records/data classes, scalar columns only; single-result finders `Optional<T>` in
  author-service, `T?` in publication-service, lists `Page<…Row>`). The adapter's `withReferences` reads the references of
  all rows with one query (`AuthorPublicationJpaRepository`/`PublicationAuthorJpaRepository`, `…IdIn`). **Never put the
  reference collection into a projection or fetch it in a paged query** (repeated rows, paging in memory).
- Entities are loaded only by `save` (by id) and the derived `deleteBy<key>` (which removes them: cascade, orphan
  removal, Envers). `AuthorPersistenceAdapter.save` loads the managed entity when the domain object has an id, else
  starts from a new one.
- Persistence conversions: `AuthorEntity.toDomain()`, `AuthorRow.toDomain(references)` and `AuthorEntity.updateFrom(author)`.
  `updateFrom` **merges onto the managed entity**: it copies the scalar fields and diffs the reference rows (keeps and
  updates the status in place, removes missing ones via orphanRemoval, adds new ones). **Never rebuild the entity or the
  collection on update:** it would churn rows and change the Envers audit trail.
- Public keys are `@NaturalId` (ISNI, ISBN), unique. References store the other side's key plus a copy of its details
  (`author_publication`: isbn, title, description, release_date, type, status; `publication_author`: isni, name,
  surname, email, status). Rows stored before the copy existed have null details. There are no cross-service foreign keys.
- Entity constraints mirror the DTO's (`@NotBlank`/`@Size`) where every stored row satisfies them. Hibernate validates
  before each insert/update (`jakarta.validation.ConstraintViolationException`).

## Cache (Spring Cache, Redis)

- `@Cacheable` only on the catalog controllers' single reads. **Never cache a repository port or a use case**: `update` and the
  saga compare the state before and after, a stale one gives wrong events.
- `@DomainEvents` on the root entity: Spring Data publishes `AuthorChanged`/`PublicationChanged` on the repository's `save*` and
  `delete(entity)`; `*CacheEviction` evicts after the commit. **A derived `deleteBy…` or a bulk query publishes nothing: don't
  write with them.** No `@CacheEvict` inside the transaction.
- The cache name stands in the controller and in `*CacheEviction` (adapters don't depend on each other): keep them equal.
- Values are the DTOs as JSON. An entry that can't be read (changed DTO) counts as a miss.

## Read replica (optional, `booksmanager.datasource.replica.*`)

- `@Transactional(readOnly = true)` = may read from the replica, which lags behind (`ReadOnlyRoutingDataSource` in common: anonymous
  readers only). **A use case whose answer is cached or compared with a later state gets a plain `@Transactional`**, like `findByIsni`/`findByIsbn`.
- Tested by `*ReadReplicaIntegrationTest` with a second H2 database as the replica.
