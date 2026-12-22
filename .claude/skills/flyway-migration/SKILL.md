---
name: flyway-migration
description: Change the Flyway-managed schema of author-service or publication-service (pre-production: always in V1__init_schema.sql, no new migration files) so that it runs on H2 and PostgreSQL and keeps the Envers bm_aud tables in step. Use for any schema change (new column, table, index, constraint, data fix).
argument-hint: "<service> <short_description>"
---

# Schema change (Flyway)

Arguments: $ARGUMENTS

1. **The product is not productive yet: edit `<service>/src/main/resources/db/migration/V1__init_schema.sql` in place.
   Never add a `V2__…` file** (a hook blocks it) until the user says the product is productive.
2. Write V1 as the final schema: change the `create table` itself, no `alter table` or backfill. Comments describe the
   current state, not the change.
3. Qualify every table with its schema: `bm.<table>`. For each audited table, apply the same column change to
   `bm_aud.<table>_aud` (all columns nullable there; no unique/FK constraints). A new audited table needs its `_aud`
   table (`id`, `rev integer not null`, `revtype smallint`, the audited columns, PK `(id, rev)`): copy the pattern
   from `V1__init_schema.sql`. `bm.outbox` and `bm.reply_outbox` are not audited.
4. **Portable SQL (H2 in PostgreSQL-ish mode with `DATABASE_TO_LOWER=TRUE`, and PostgreSQL):** unquoted lower-case names;
   standard types (`varchar(n)`, `date`, `timestamp`, `bigint`,
   `boolean`); typed literals (`date '2024-01-31'`). No `IF NOT EXISTS` tricks, no PL/pgSQL.
5. Existing databases fail checksum validation and must be recreated (`docker compose down -v`, deletes all data of the
   stack): tell the user, don't run it without asking.
6. Seed data: if `data.sql` must fill the new column, keep it idempotent (`insert … select … where not exists`).
7. Mirror the entity (`@Column`, constraints) and the `…Row` projection in the same change.
8. Verify on H2: `./mvnw -pl <service> -am test -Dtest='SeedDataScriptTest,*ServiceIntegrationTest' -Dsurefire.failIfNoSpecifiedTests=false`.
   For PostgreSQL, start the stack on recreated databases (step 5) and check the log for `Successfully applied`.
