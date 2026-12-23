# CLAUDE.md

Guidance for Claude Code when working in `frontend-mfe/`, the micro-frontend variant of the booksmanagement web UI.
`../frontend-spa/` is the same UI as one single-page app, kept for comparison: a feature change usually needs
the same change there.

## Overview

Angular **22** (Material/CDK 22, TypeScript 6) single-page app split into **micro-frontends** with
**Native Federation** (`@angular-architects/native-federation` 22, esbuild, import maps; no webpack/Module
Federation). One CLI workspace, three applications plus a source library:

| Project | Role | Dev port | Mounted at |
|---|---|---|---|
| `projects/shell` | host: toolbar, home, loads the remotes at runtime | 4200 | `/` |
| `projects/authors` | remote: exposes `./routes` = `AUTHOR_ROUTES` | 4201 | `/authors` |
| `projects/publications` | remote: exposes `./routes` = `PUBLICATION_ROUTES` | 4202 | `/publications` |
| `projects/shared` | `@bm/shared` (tsconfig path, no build step): API base (runtime `config.js`), mount points, saga status, save errors, validation limits, global `styles.css` | – | – |

Architecture and conventions follow `../../test-angular/crud-angular21-ui` (standalone components, zoneless,
signals, `rxResource`, signal forms, resolvers, Angular 20+ file naming, grouped by feature). Differences:
Keycloak/OIDC instead of the reference's auth (see Auth below), no Bootstrap/jQuery (plain CSS + Material, common classes in
`projects/shared/styles.css`), Vitest instead of Karma, no Cypress yet. Node ^22.22 or ^24.15 (nvm 24.22.2 here).

## Commands

```bash
npm install
npm run start:all              # remotes on :4201/:4202 + shell on :4200 (open http://localhost:4200)
npm start                      # shell only; a remote not running shows its "not available" page
npm run start:authors          # one remote standalone (its own small app, same URLs: /authors/...)
npm run build                  # production builds -> dist/{shell,authors,publications}/browser
npm test                       # Vitest (jsdom, no browser needed), all three projects
npm run lint                   # ESLint (angular-eslint, eslint.config.js)
npx ng test authors --watch=false                     # one project
npx ng test authors --watch=false --include '**/author-form.spec.ts'
```

The dev servers proxy `/api/authors`, `/api/admin/authors` → `localhost:8081` and `/api/books`, `/api/admin/books` → `localhost:8082` (`proxy.conf.json`),
so run the services (`./mvnw -pl author-service spring-boot:run`, …); the compose services publish no host ports. To use
those, `npm run start:gateway` proxies `/api` to compose's API gateway on `:4280` (`proxy.gateway.conf.json`); start compose with
`BM_HTTP_PORT=4280 docker compose up -d` (the gateway's default port is the dev server's).
It starts all three dev servers; only the shell needs the proxy (the remotes' pages run on its origin).

## Micro-frontend rules

- **Boundaries**: a remote never imports from the shell or the other remote; all three may import `@bm/shared`,
  which imports from no application. Cross-MFE navigation is by URL only, built from `AUTHORS_ROUTE` /
  `PUBLICATIONS_ROUTE` (`@bm/shared/routes.ts`, the shell ↔ remote contract).
- **Exposed module**: each remote exposes only its feature routes (`federation.config.mjs` `exposes['./routes']`).
  Renaming the export (`AUTHOR_ROUTES`) means changing `shell/src/app/app.routes.ts` too.
- **Loading**: `shell/src/main.ts` calls `initFederation('federation.manifest.json')` before importing anything
  shared (it only `import type`s), then `bootstrap.ts` provides the returned `loadRemoteModule` as
  `LOAD_REMOTE_MODULE`. `remoteRoutes(name, export)` (`core/federation/remote-routes.ts`) is the `loadChildren`;
  when a remote fails to load it returns a `**` route to `RemoteUnavailable`, so the rest keeps working.
- **Manifest**: dev `shell/public/federation.manifest.json` (remote dev servers); docker overwrites it with
  `docker/federation.manifest.json` (`/mfe/<name>/remoteEntry.json`, proxied by the shell's nginx to the remote
  containers, so the remotes are same-origin with the shell).
- **API base**: `API_URL` (`@bm/shared/api.ts`) is read at start-up from `window.__BM_CONFIG__`, set by
  `config.js` (a classic script in the shell's `index.html`): dev `shell/public/config.js` = `/api` (proxied),
  docker = `BM_API_URL`, written by `docker/bm-config.py` (the image's entrypoint) at container start (compose:
  `http://localhost:4200/api`, the gateway on another origin; image default `/api`).
  Without `config.js` (standalone remote dev apps, tests) it is `/api`. Build URLs from `API_URL`, never
  hard-code `/api`.
- **Sharing**: `@angular/*` (all secondary entry points, `keepAll`), RxJS, tslib and `@bm/shared` (via
  `mappingsFromWorkspace`, singleton) are shared; keep the three `federation.config.mjs` in sync. The
  Node-only `@angular/cdk|material/schematics` entry points must stay in `skip`.
- **Auth**: only the shell knows Keycloak; the remotes see the shell's `AuthSession` (a `@bm/shared` class, so the
  same DI token in all three) and get the token through the shell's `HttpClient` interceptor. A remote's standalone
  dev app is signed out.
- **Providers**: remote code runs in the shell's injector, so app-wide providers (`provideHttpClient`,
  `provideRouter(…, withComponentInputBinding())`, zoneless) are in `shell/src/app/app.config.ts`; each remote's
  own `app.config.ts` repeats them for its standalone dev app only. Services are `providedIn: 'root'`.
- The two remotes are structural mirrors: a change in one usually needs the symmetric change in the other.

## Feature layout (per remote, e.g. `authors/src/app/features/authors/`)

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
  (`@bm/shared`), 404 = gone, anything else generic.
- List endpoints are paged (`?page=0&size=20`, max size 100; `{content, page, size, totalElements, totalPages}`, ordered
  by ISNI/ISBN): `@bm/shared` `page.ts` has the types, `getPage` (tables) and `getAllPages` (the lookups, which need every
  option/label: page after page). The lists keep the last page on screen while another loads and don't sort.
- References are edited with a `mat-select multiple` bound to an ISBN/ISNI array; keys the lookup doesn't know
  stay selectable (labelled `Publication <isbn>` / `Author <isni>`). New references are PENDING until the other
  service confirms them (Kafka saga); unknown keys get removed by the backend.
- Component class layout, signals-only state, no bare `subscribe()` (`rxResource`, `firstValueFrom`,
  `takeUntilDestroyed`), `protected readonly` template members, OnPush: as in the reference project.

## Auth (Keycloak, OpenID Connect)

- Contract in `@bm/shared` `auth.ts`: abstract `AuthSession` (`user` signal: `name`, `librarian`;
  `login`/`logout`/`token`), the one permission rule `canEdit(user)` (librarians add, edit and delete; reading is
  public: the same rule the services enforce), the guard `librarianOnly(otherwiseUrl)` (`canActivate` of the
  `new`/`:isni/edit` routes; not `canMatch`, or `new` would fall through to `:isni`) and `authInterceptor` (bearer token on requests to `API_URL` only). Without a provider,
  `AuthSession` is a `StaticSession(null)` (signed out): tests provide `{ provide: AuthSession, useValue: new
  StaticSession(user) }`.
- Implementation: the shell's `core/auth/keycloak-session.ts` (keycloak-js, realm `booksmanagement`, public client `bm-ui`, code flow + PKCE, tokens in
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

Vitest via `@angular/build:unit-test` (jsdom, zoneless TestBed, `vi.fn`/`vi.spyOn`). Specs only run inside a
project's own folder, so `@bm/shared` is tested from `shell/src/shared-lib/`. Conventions as in the reference:
`provideRouter([])`, `provideHttpClient(), provideHttpClientTesting()` + `HttpTestingController` with relative
URLs and `verify()`; resources start on the first `fixture.detectChanges()`, then flush, then `whenStable()`.
The detail and form components fire two requests (the aggregate and the lookup) — flush both. Forms are driven
through `component.model` and `submit(component.xForm)`. Shell routing is tested with `RouterTestingHarness`
and a fake `LOAD_REMOTE_MODULE`.

## Deployment

`frontend-mfe/Dockerfile` (context `frontend-mfe/`): one build stage (`npm ci`, three `ng build`s), then one nginx target
per app: `shell`, `authors`, `publications`. Like the SPAs, the MFE is hosted **outside the API gateway**, as if from
another host: `../docker-compose.yaml` publishes the shell's nginx at http://localhost:4300 (`BM_MFE_HTTP_PORT`, network
`bm-ui`). The remotes have no host port: the shell's nginx proxies `/mfe/<name>/` to `authors-mfe`/`publications-mfe`
(prefix stripped), so all three are same-origin. Its config `docker/nginx-shell.conf.template` is rendered at container
start (`BM_AUTHORS_MFE_URL`, `BM_PUBLICATIONS_MFE_URL`, defaults in the Dockerfile); it also adds the security headers, gzip,
the SPA fallback and no-cache for manifest/`config.js`/`index.html` (`add_header` at server level only). It answers other
`/mfe/...` paths with 404, and a remote that is down with 502; either way the shell shows "not available". The remotes'
(`docker/nginx-remote.conf`): no-cache for `remoteEntry.json`. A new remote needs a location in the template with its URL
variable (Dockerfile, Helm chart) and an entry in `docker/federation.manifest.json`. The APIs are called
cross-origin at `BM_API_URL` (`http://localhost:4200/api`, Traefik). Its `api-cors` middleware
allows the MFE origin (`BM_MFE_ORIGIN`), methods GET/POST/PUT/DELETE and the headers `Authorization`, `Content-Type`,
`X-Request-Id`: a new request header must be added there (and in the Helm chart's `api-cors`), or the preflight
fails. The Helm chart in `../k8s/` does the same with a NodePort Service for the shell (http://localhost:14300).
The repo root `.dockerignore` excludes `frontend-mfe/` (the services' build context is the root).
