---
name: add-field
description: Checklist for adding (or renaming/removing) a field on an aggregate (Author in author-service, Publication in publication-service) or on a reference copy, through domain, DTO, mappers, entity, projection, Flyway schema V1 (+ _aud), tests, all three frontends and E2E. Use whenever a new property must appear in the REST API or the database.
argument-hint: "<service> <Aggregate>.<field>: <type> [constraints]"
---

# Add a field to an aggregate

Arguments: $ARGUMENTS

Work through every step and tick it off. Paths are relative to the service (`author-service` Java with MapStruct, or
`publication-service` Kotlin with extension functions). Package root: `org/tuxotpub/booksmanager/<author|publication>/`.

1. **Domain:** `domain/<Aggregate>` (immutable class: constructor, `hasSameStateAs`, `requestedOver`, Kotlin also `toString`, copying
   helpers; the reference `PublicationReference`/`AuthorReference` is a class too: constructor,
   `withDetailsOf`, `hasSameStateAs`). Java: add a `with<Field>` only if needed; a field is
   automatically in `Author`'s builder; a required field is checked in the DTO (step 2), not again in the constructor. Keep `domain` free of framework imports (Java: only Lombok is allowed).
   If the field affects the saga copy (it belongs to the details the other side stores), see step 9.
2. **DTO:** `adapter/inbound/web/<Aggregate>Dto` + Bean Validation (`@NotBlank`/`@Size(max = MAX_LENGTH)`; Kotlin needs
   `@field:`). Keep the JSON stable: adding is fine, renaming or removing breaks the UIs.
3. **DTO mapping:** Java `AuthorDtoMapper` (by name, from `Author` by `expression`, or a `@Named` default method; `unmappedTargetPolicy=ERROR` will
   tell you). Kotlin `PublicationDtoMapper.kt`: both `toDomain()` and `toDto()`. Trim text.
4. **Entity:** `adapter/outbound/persistence/<Aggregate>Entity` (+ the same constraints if every stored row satisfies
   them; mind existing rows). **Projection:** `<Aggregate>Row` (+ the derived finder still selects it by property name).
5. **Entity mapping:** `toDomain()`, `Row.toDomain(references)` **and** `updateFrom` (merge onto the managed entity;
   never rebuild it). Java: `AuthorEntityMapper` (`updateFrom` by `expression`).
6. **Schema:** use the `flyway-migration` skill (edit `V1__init_schema.sql`, no new migration file): change `bm.<table>` **and** `bm_aud.<table>_aud`, H2 + PostgreSQL.
   Nullable or with a default when existing rows have no value. Update `data.sql` only if the seed should carry the
   value (keep it idempotent).
7. **Sort (optional):** to make it sortable, add it to the `SORT` pattern in `*CatalogApi` (the entity property must have the same name).
8. **Tests:** domain test, `*DtoMapper`/`*ControllerTest` (mapping + validation 400), `*EntityMapperTest` (updateFrom),
   `*ServiceIntegrationTest`/`*ControllerTestIT` where the JSON shape is asserted. Fixtures `TestPublications`/`TestAuthors`.
9. **Reference copy (only if the field is part of the details the other service copies):** the other service's
   reference domain class (`Publication` in author-service / `Author` in publication-service), its child-table entity +
   migration, the Kafka/outbox payloads (`*Message`) on both sides (writer and the other service's reader, nullable),
   and `refresh*`/`confirm*`. Payloads must stay readable by old rows (nullable).
10. **Frontends (all three):** `frontend-spa/src/app/features/<feature>/`, `frontend-spa-react/src/features/<feature>/` and
    `frontend-mfe/projects/<remote>/src/app/features/<feature>/`:
    the model in `data/`, form, detail page, list if shown, validation limits in `shared`, specs. Run `npm test` in each.
11. **E2E:** `e2e-tests/.../BooksManagementIT` if labels or form fields change.
12. **Docs:** `docs/technical-reference.md` / readme if they describe the shape.
13. Verify: `./mvnw -pl <service> -am verify`. Then run the `service-parity-checker` agent if the other service has an
    equivalent field.
