---
paths:
  - "**/adapter/inbound/web/**"
  - "booksmanagement-common/**"
  - "**/config/SecurityConfig.*"
  - "**/config/OpenApiConfig.*"
  - "keycloak/**"
---

# Web API, errors, paging, security

## Controllers

- Controllers are interface-driven. `*CatalogApi`/`*AdminApi` carry everything that defines the HTTP API:
  `@RequestMapping`/`@…Mapping`, `@PathVariable`/`@RequestParam`/`@RequestBody`, `@Valid` and the parameter
  constraints, `@Tag`/`@Operation`/`@SecurityRequirement`. The `@RestController` implements the interface with plain
  parameters and only delegates. **Don't repeat annotations on the overriding methods:** Hibernate Validator rejects
  parameter constraints and `@Valid` added in an override (`ConstraintDeclarationException`). Spring MVC and springdoc find
  the interface's annotations anyway.
- One controller per audience: `AuthorCatalogController`/`PublicationCatalogController` (public reads) and
  `AuthorAdminController`/`PublicationAdminController` (librarians: `POST`/`PUT`/`DELETE`). Paths are in the `PATH`
  constants of the interfaces. Endpoints: catalog `GET /api/authors[/{isni}]`, `/api/books[/{isbn}]`. Admin `POST`/`PUT /api/admin/authors`,
  `DELETE /api/admin/authors/{isni}` (same for `/api/admin/books`).
- Web conversions: `AuthorDto.toDomain()` / `Author.toDto()` (MapStruct `AuthorDtoMapper` in author-service). Text
  fields and reference keys are trimmed, because the use cases don't trim. The controllers likewise validate
  (`@NotBlank @Size(max = MAX_LENGTH)`) and trim the key path variables. The reference list may be missing or
  empty, its order is kept, and the same key twice (compared trimmed) is a 400: `@UniqueIsbns` / `@UniqueIsnis`, the services' own
  constraints. The aggregate doesn't check again: its references are equal by key, so its set holds each only once. A reference's `status` is response-only: it is accepted and ignored on
  input, so GET → PUT round-trips work with `fail-on-unknown-properties`.
- Clients send full references, never ids: `PublicationRefDto` (`isbn` + `title` required) and `AuthorRefDto`
  (`isni`, `name`, `surname`, `email` required).
- Client input is validated only by the DTO annotations (`@NotBlank`/`@Size`/`@UniqueIsbns`/`@UniqueIsnis`, `@Valid` in the admin
  controllers → 400 with `errors`). The use cases don't re-check it. `update` requires an existing aggregate.
- If a controller ever needs the token, take `JwtAuthenticationToken` as a parameter: it is resolved as the request
  principal and works in standalone MockMvc with `.principal(...)`. Don't use `@AuthenticationPrincipal` (standalone
  MockMvc doesn't resolve it).

## JSON shape (stable: the UIs' contract)

Authors `{isni, name, surname, email, publications:[{isbn, title, …, status}]}`, publications
`{isbn, title, description, releaseDate, type, authors:[{isni, name, surname, email, status}]}`. `releaseDate` is
`dd.MM.yyyy`. The DTOs define the shape: keep it stable.

## Error responses (RFC 9457)

- Every error is a `ProblemDetail` (`application/problem+json`): `type` (`about:blank`), `title`, `status`, `detail`,
  `instance` (request path) + `correlationId` (same as the `X-Request-Id` response header and the logs) and, for bean
  validation, `errors: [{field, message}]` (never the rejected values). This is the UI's contract:
  `frontend-spa/src/app/shared/save-errors.ts`, `frontend-spa-react/src/shared/save-errors.ts` and
  `frontend-mfe/projects/shared/src/save-errors.ts` show `detail` of 400/409.
- `detail` is always client-safe text: never `e.message` of a library/JDBC/Jackson exception. Unexpected exceptions →
  500 with a generic detail (message and stack trace in the ERROR log only). `DataIntegrityViolationException` (unique
  email/ISBN) and optimistic locking → 409 with a generic detail. Spring MVC's own exceptions (unreadable or
  unknown-property body, 405, 415, unknown path…) → Spring's standard generic problems. Type mismatches don't echo the value.
- Not-found is a domain exception (`AuthorNotFoundException`/`PublicationNotFoundException`) → 404. Domain exceptions
  are mapped by the service's `*WebExceptionHandler` (via `ApiProblems.of`), which is `@Order(HIGHEST_PRECEDENCE)` so the
  shared handler's catch-all `Exception` → 500 doesn't win. Their messages are written for the client (they become the
  `detail`), with no internals.
- A new client error = a domain exception with a client-written message + a handler in `*WebExceptionHandler`.
- `RestResponseExceptionHandler.handleExceptionInternal` is the single exit of the shared handler. It logs
  (`ApiProblems.log`: 4xx WARN, 5xx ERROR + stack) and completes the problem (`instance`, `correlationId`).

## Paged lists

- Every endpoint returning a list of DTOs takes `page` (from 0) and `size` (default 20, max 100; out of range → 400
  with `errors`) and answers `PageDto` `{content, page, size, totalElements, totalPages}`.
- Optional `sort=<property>[,asc|desc]` (one criterion). The property is a DTO field name, whitelisted per endpoint by
  `@Pattern(regexp = <SORT>, message = SortParameter.MESSAGE)` in the `*CatalogApi` (`AuthorCatalogApi.SORT`:
  `isni|name|surname|email`; `PUBLICATION_SORT`: `isbn|title|releaseDate|type`). An unknown property → 400 with `errors`.
- The persistence adapter passes it on as the entity property of the same name, nulls last. It always appends the
  public key + id, so without `sort` the order is by public key and pages never overlap.
- Shared in common: `common/paging` (`PageQuery(page, size, sort: List<SortOrder>)`, `SortOrder`, `PageResult`) and
  `common/web` (`PageDto` shape + limits, `PageDto.of(result, query) { it.toDto() }` in the controllers;
  `SortParameter.parse`/`DIRECTION`/`MESSAGE`). A new list endpoint does the same (skill `add-list-endpoint`). A new
  sortable property must be an entity property of the same name. The UIs' lookups load all pages.

## Security (Keycloak, OAuth2 resource servers)

- Keycloak (compose service `keycloak`, own database `keycloak`, realm file `keycloak/realm-booksmanagement.json`) issues the
  tokens. The realm is **imported on first start only**: after changing the realm, delete it in the admin console and restart Keycloak.
- **One realm role: `librarian`.** It adds, edits and deletes authors and publications. Reading is public, so there is
  no other role. Users are created by a Keycloak admin (no self sign-up). Demo user: `librarian@bm.local` / `librarian`.
  Clients: public `bm-ui` (UIs, code + PKCE; mapper: audience `bm-api`) and confidential `bm-e2e` (dev/test only; its
  service account is a librarian, used by the E2E tests' API set-up and clean-up). Authors are data, not users: they have no login.
- Both services: `ApiSecurity.apply(http, handlerExceptionResolver)` (stateless, no CSRF, JWT via
  `KeycloakJwtAuthenticationConverter`: `realm_access.roles` → `ROLE_LIBRARIAN`) + their own rules in `config/SecurityConfig`.
  `spring.security.oauth2.resourceserver.jwt.*`: `jwk-set-uri` = Keycloak as the service reaches it (`KEYCLOAK_URL`,
  docker `http://keycloak:8080`), `issuer-uri` = as the browser reaches it (`KEYCLOAK_ISSUER_URI`,
  `http://localhost:8180/realms/booksmanagement`), audience `bm-api`. Nothing is fetched at start-up (tests and AOT
  training need no Keycloak).
- Rules are URL-based only. Only the admin path and the admin OpenAPI description require librarian. Everything else is
  public (`.anyRequest().permitAll()`).
- OpenAPI (springdoc) has two groups: `catalog` (`/v3/api-docs/catalog`, public, `ApiSecurity.PUBLIC_API_DOCS`) and
  `admin` (`/v3/api-docs/admin`; it and the ungrouped `/v3/api-docs` are `ApiSecurity.API_DOCS`, librarian). Swagger UI
  is public and opens on `catalog`. It can't load `admin`: it sends no token when fetching a description, so it gets a 401.
- 401/403 from the filter chain are resolved through Spring MVC's `HandlerExceptionResolver`, so
  `RestResponseExceptionHandler` answers them as problems (401 with `WWW-Authenticate: Bearer[ error="invalid_token"]`).
- Tests: integration tests use `spring-security-test`'s `jwt()` post-processor (`.with(librarian)`). A `jwt()` without
  authorities is a signed-in non-librarian (403 on changes). Mutating requests without a token get a 401.
