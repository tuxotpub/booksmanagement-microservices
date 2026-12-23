# CLAUDE.md

Guidance for Claude Code when working in `frontend-spa/`, the single-page variant of the booksmanagement web UI.
`../frontend-mfe/` is the same UI as micro-frontends (Native Federation), kept for comparison: a feature change
usually needs the same change there.

## Overview

Angular **22** (Material/CDK 22, TypeScript 6) single-page app: one CLI project (`books-manager`, sources in `src/`),
built with `@angular/build:application` (esbuild).

```
src/main.ts, index.html, styles.css     bootstrap, global styles (common page classes, saga status badges)
src/app/app.config.ts, app.routes.ts    providers (zoneless, router with input binding, HttpClient), top-level routes
src/app/core/layout/header/             toolbar with the navigation
src/app/features/home/                  landing page
src/app/features/authors/               lazy-loaded at /authors (AUTHOR_ROUTES)
src/app/features/publications/          lazy-loaded at /publications (PUBLICATION_ROUTES)
src/app/shared/                         API base, mount points, saga status, save errors, validation limits
```

Architecture and conventions follow `../../test-angular/crud-angular21-ui` (standalone components, zoneless,
signals, `rxResource`, signal forms, resolvers, Angular 20+ file naming, grouped by feature). Differences:
Keycloak/OIDC instead of the reference's auth (see Auth below), no Bootstrap/jQuery (plain CSS + Material, common classes in `src/styles.css`),
Vitest instead of Karma, no Cypress yet. Node ^22.22 or ^24.15 (nvm 24.22.2 here).

## Commands

```bash
npm install
npm start                      # http://localhost:4200
npm run build                  # production build -> dist/books-manager/browser
npm test                       # Vitest (jsdom, no browser needed)
npm run lint                   # ESLint (angular-eslint, eslint.config.js)
npx ng test --watch=false --include '**/author-form.spec.ts'
```

The dev server proxies `/api/authors`, `/api/admin/authors` → `localhost:8081` and `/api/books`, `/api/admin/books` → `localhost:8082` (`proxy.conf.json`),
so run the services (`./mvnw -pl author-service spring-boot:run`, …); the compose services publish no host ports. To use
those, `npm run start:gateway` proxies `/api` to compose's API gateway on `:4280` (`proxy.gateway.conf.json`); start compose with
`BM_HTTP_PORT=4280 docker compose up -d` (the gateway's default port is the dev server's).
API base: `API_URL` (`shared/api.ts`) is read at start-up from `window.__BM_CONFIG__`, set by `config.js` (a classic
script in `index.html`): dev `public/config.js` = `/api` (proxied), docker = `BM_API_URL`, written by
`docker/bm-config.py` at container start (the API is on another origin). Without `config.js` (tests) it is `/api`.
Build URLs from `API_URL`, never hard-code `/api`.

## Structure rules

- `shared/` is stateless and feature-free: it imports from no feature. Features link to each other by URL, built
  from `AUTHORS_ROUTE` / `PUBLICATIONS_ROUTE` (`shared/routes.ts`); each feature reads the other service through
  its own read-only lookup (`publication-lookup.ts` / `author-lookup.ts`), not through the other feature's code.
- The two features are structural mirrors: a change in one usually needs the symmetric change in the other.
- App-wide providers are in `app.config.ts`; services are `providedIn: 'root'`.

## Feature layout (per feature, e.g. `src/app/features/authors/`)

```
authors.routes.ts        '' list, 'new' + ':isni/edit' form (resolver, librarians), ':isni' detail
data/                    author.ts (API types, authorLink), author-service.ts (reads on /api/authors, writes on /api/admin/authors),
                         author-resolver.ts (blank author for 'new', RedirectCommand to the detail page on error),
                         publication-lookup.ts (read-only GET /api/books for titles/options; pages work without it)
author-list/             table with server-side paging (rxResource + mat-paginator), delete + reload
author-detail/           read-only page: fields, references with saga status, Refresh while PENDING, delete
author-form/             signal form; author-form-model.ts holds the model, schema and API⇄form mapping
```

- API shape = the backend DTOs, without technical ids: an author is identified by its `isni` (ISNI, a plain
  string like the ISBN: trimmed, no format check), a publication by its `isbn`; both
  are required on create and fixed afterwards (the form disables them in edit mode; PUT sends them in the body).
  Pages are `/authors/<isni>` and `/publications/<isbn>` (path segments URL-encoded by the data services).
  References: `publications: [{isbn, status}]` / `authors: [{isni, status}]`, publication `releaseDate` as `dd.MM.yyyy` (form uses `yyyy-MM-dd`,
  `toIsoDate`/`toApiDate`). `status` is response-only: requests send references without it. Blank optional
  strings are sent as null. Backend errors are RFC 9457 problems `{type, title, status, detail, instance,
  correlationId, errors?}`; the `detail` of a 400/409 is shown as one form-level error by `saveErrors`
  (`shared/`), 404 = gone, anything else generic.
- List endpoints are paged (`?page=0&size=20`, max size 100; `{content, page, size, totalElements, totalPages}`, ordered
  by ISNI/ISBN): `shared/page.ts` has the types, `getPage` (tables) and `getAllPages` (the lookups, which need every
  option/label: page after page). The lists keep the last page on screen while another loads and don't sort.
- References are edited with a `mat-select multiple` bound to an ISBN/ISNI array; keys the lookup doesn't know
  stay selectable (labelled `Publication <isbn>` / `Author <isni>`). New references are PENDING until the other
  service confirms them (Kafka saga); unknown keys get removed by the backend.
- Component class layout, signals-only state, no bare `subscribe()` (`rxResource`, `firstValueFrom`,
  `takeUntilDestroyed`), `protected readonly` template members, OnPush: as in the reference project.

## Auth (Keycloak, OpenID Connect)

- Contract in `shared/auth.ts`: abstract `AuthSession` (`user` signal: `name`, `librarian`;
  `login`/`logout`/`token`), the one permission rule `canEdit(user)` (librarians add, edit and delete; reading is
  public: the same rule the services enforce), the guard `librarianOnly(otherwiseUrl)` (`canActivate` of the
  `new`/`:isni/edit` routes; not `canMatch`, or `new` would fall through to `:isni`) and `authInterceptor` (bearer token on requests to `API_URL` only). Without a provider,
  `AuthSession` is a `StaticSession(null)` (signed out): tests provide `{ provide: AuthSession, useValue: new
  StaticSession(user) }`.
- Implementation: `core/auth/keycloak-session.ts` (keycloak-js, realm `booksmanagement`, public client `bm-ui`, code flow + PKCE, tokens in
  memory, silent `check-sso` via `public/silent-check-sso.html`, start-up never waits more than 8 s for Keycloak).
  Started by `provideAppInitializer` in the app config, provided as `{ provide: AuthSession, useExisting:
  KeycloakSession }`. The only realm role is `librarian` (`user().librarian`); there is no self sign-up.
- Keycloak URL: `window.__BM_CONFIG__.authUrl` from `config.js` (dev: `http://localhost:8180`; docker: `BM_AUTH_URL`,
  written by `docker/bm-config.py`). The redirect URIs of `bm-ui` allow the dev server (`http://localhost:4200/*`), the
  compose origins (`:4300`, `:4400`, `:4500`), the kind origins (`:14300`, `:14400`, `:14500`) and the staging origins
  (`BM_SPA_ORIGIN`/`BM_REACT_ORIGIN`/`BM_MFE_ORIGIN` of the Keycloak container, placeholders in the realm file).
- UI rules: New/Edit/Delete of authors and publications for librarians only (`canEdit`, a component's `editable()`
  signal); everybody else just reads. `saveErrors` shows the `detail` of 403 too; 401 asks to sign in again.

## Tests

Vitest via `@angular/build:unit-test` (jsdom, zoneless TestBed, `vi.fn`/`vi.spyOn`). Conventions as in the
reference: `provideRouter([])`, `provideHttpClient(), provideHttpClientTesting()` + `HttpTestingController` with
relative URLs and `verify()`; resources start on the first `fixture.detectChanges()`, then flush, then
`whenStable()`. The detail and form components fire two requests (the aggregate and the lookup) — flush both.
Forms are driven through `component.model` and `submit(component.xForm)`. Top-level routing is tested with
`RouterTestingHarness` (`app.routes.spec.ts`).

## Deployment

`frontend-spa/Dockerfile` (context `frontend-spa/`): `npm ci` + `ng build`, then nginx serving `dist/books-manager/browser`
(`docker/bm-config.py`, the image's entrypoint, writes `config.js` from `BM_API_URL`/`BM_AUTH_URL` at container start). Like
the other two UIs, the SPA is hosted **outside the API gateway**: `../docker-compose.yaml` publishes its nginx at
http://localhost:4400 (`BM_SPA_HTTP_PORT`, network `bm-ui`). The browser calls the APIs cross-origin at `BM_API_URL`
(`http://localhost:4200/api`, Traefik), whose `api-cors` middleware allows this origin (`BM_SPA_ORIGIN`), the methods
GET/POST/PUT/DELETE and the headers `Authorization`, `Content-Type`, `X-Request-Id`: a new request header must be added
there (and in the Helm chart's `api-cors`), or the preflight fails. The nginx config (`docker/nginx.conf`) adds the
security headers, gzip, the SPA fallback and no-cache for `index.html`/`config.js` (`add_header` at server level only).
The Helm chart in `../k8s/` does the same with a NodePort Service (http://localhost:14400). The repo root `.dockerignore`
excludes `frontend-spa/` (the services' build context is the root).
