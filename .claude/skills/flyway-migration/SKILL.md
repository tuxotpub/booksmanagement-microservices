---
name: flyway-migration
description: Create a new Flyway migration in author-service or publication-service that runs on H2 and PostgreSQL and keeps the Envers bm_aud tables in step. Use for any schema change (new column, table, index, constraint, data fix).
argument-hint: "<service> <short_description>"
---

# New Flyway migration

Arguments: $ARGUMENTS

1. Find the next version: `ls <service>/src/main/resources/db/migration/` → `V<max+1>__<snake_case_description>.sql`.
   **Never edit an existing migration** (checksum validation fails on start; a hook blocks it). The only exception is
   one you created in this same uncommitted change that has not run anywhere yet.
2. Start with a comment that says why (see `V7__publication_details.sql`).
3. Qualify every table with its schema: `bm.<table>`. For each audited table, apply the same column change to
   `bm_aud.<table>_aud` (all columns nullable there; no unique/FK constraints). A new audited table needs its `_aud`
   table (`id`, `rev integer not null`, `revtype smallint`, the audited columns, PK `(id, rev)`): copy the pattern
   from `V1__init_schema.sql`. `bm.outbox` is not audited.
4. **Portable SQL (H2 in PostgreSQL-ish mode with `DATABASE_TO_LOWER=TRUE`, and PostgreSQL):** unquoted lower-case names;
   one statement per `alter table … add column …`; standard types (`varchar(n)`, `date`, `timestamp`, `bigint`,
   `boolean`); typed literals (`date '2024-01-31'`). No `IF NOT EXISTS` tricks, no PL/pgSQL, no `ALTER COLUMN … TYPE … USING`
   (H2 doesn't support it; recreate the column instead).
5. New `NOT NULL` column on a table with rows: add it nullable, backfill with `update`, then `alter table … alter column … set not null`.
6. Seed data: if `data.sql` must fill the new column, keep it idempotent (`insert … select … where not exists`, or an
   `update … where <col> is null`).
7. Mirror the entity (`@Column`, constraints) and the `…Row` projection in the same change.
8. Verify on H2: `./mvnw -pl <service> -am test -Dtest='SeedDataScriptTest,*ServiceIntegrationTest' -Dsurefire.failIfNoSpecifiedTests=false`.
   For PostgreSQL, `docker compose up -d --build <service>` and check the log for `Successfully applied`.
