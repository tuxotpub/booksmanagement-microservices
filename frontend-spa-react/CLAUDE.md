# CLAUDE.md

Guidance for Claude Code when working in `frontend-spa-react/`, the React variant of the booksmanagement web UI. It is
the same UI as `../frontend-spa/` (Angular), with the same pages, texts, labels and API contract; `../frontend-mfe/` is
the micro-frontend variant. A feature change usually goes into all three.

## Overview

React **19** + MUI **9** (Material UI, Emotion) single-page app, built with **Vite 8**, TypeScript ~6.0 (typescript-eslint
does not support TypeScript 7 yet). Routing: React Router 8 (declarative `<Routes>`, `React.lazy` per feature and per
page). Server state: TanStack Query 5. Node ^22.22 or >=24.15.

```
index.html, public/config.js            page shell, runtime config (classic script, before the modules)
src/main.tsx                            Keycloak init (before the first render), token provider, render <App>
src/App.tsx                             providers (theme, AuthContext, QueryClient), top-level routes, layout
src/core/                               keycloak-session.ts, query-client.ts, theme.ts, layout/ (Header, PageErrorBoundary)
src/features/home/                      landing page
src/features/authors/                   lazy-loaded at /authors/* (AuthorRoutes.tsx)
src/features/publications/              lazy-loaded at /publications/* (PublicationRoutes.tsx)
src/shared/                             API base, http (fetch), auth contract, paging, routes, saga status, save errors, validation
src/styles.css                          the same global classes as frontend-spa (page, page-header, status badges, ...)
src/test/                               setup, renderApp / mockFetch helpers
```

## Commands

```bash
npm install
npm start          # http://localhost:4200 (Vite; same port as frontend-spa: run one at a time)
npm run build      # tsc -b + vite build -> dist/
npm test           # Vitest (jsdom)
npm run lint       # ESLint (typescript-eslint, react-hooks, react-refresh)
npx vitest run src/features/authors          # some tests
npx prettier --write "src/**/*.{ts,tsx}"
```

The dev server proxies `/api/authors`, `/api/admin/authors` → `localhost:8081` and `/api/books`, `/api/admin/books` →
`localhost:8082` (`vite.config.ts`), so run the services (`./mvnw -pl author-service spring-boot:run`, …); the compose services publish no host ports. To use
those, `npm run start:gateway` proxies `/api` to compose's API gateway on `:4280` (Vite mode `gateway`); start compose with
`BM_HTTP_PORT=4280 docker compose up -d` (the gateway's default port is the dev server's).
API base: `API_URL` (`shared/api.ts`) from `window.__BM_CONFIG__` (`config.js`; docker:
written by `docker/bm-config.py` from `BM_API_URL`/`BM_AUTH_URL`). Build URLs from `API_URL`, never hard-code `/api`.

## Structure rules (as in frontend-spa)

- `shared/` is feature-free: it imports from no feature. Features link to each other by URL (`appPath(AUTHORS_ROUTE, isni)`,
  segments URL-encoded); each reads the other service through its own read-only lookup (`publication-lookup.ts` /
  `author-lookup.ts`).
- The two features are structural mirrors: `data/` (API types + links, `*-service.ts` with the HTTP calls and query keys,
  lookup, `*-queries.ts` with the TanStack Query hooks), `*-list/`, `*-detail/`, `*-form/` (`*FormPage.tsx` loads the
  aggregate = the Angular resolver; `*Form.tsx`; `*-form-model.ts` with model, validation and API⇄form mapping).
- API shape, public keys (ISNI/ISBN, fixed after create), `releaseDate` `dd.MM.yyyy` ⇄ `yyyy-MM-dd`, references
  without `status` in requests, blank optional strings → null, paging (`getPage` for tables, `getAllPages` for the
  lookups), RFC 9457 problems → `saveErrorMessage`: identical to `../frontend-spa/CLAUDE.md`.
- Data loading: pages don't call `useQuery`/`useMutation` themselves but the feature's hooks in `data/*-queries.ts`
  (`use<Aggregate>Page`, `use<Aggregate>`, `useSave<Aggregate>`, `useDelete<Aggregate>`, the lookup's `use*Options`),
  which own the `*Keys`, `placeholderData: keepPreviousData` for lists (last page stays on screen) and the
  invalidation of `*Keys.all` after a mutation. Navigation after a mutation stays in the page
  (`mutate(value, { onSuccess })`). No retries, no refetch on focus (`core/query-client.ts`).
- Errors: `core/layout/PageErrorBoundary.tsx` (around the routed page in `App.tsx`'s `Layout`) catches render errors and
  failed lazy chunks; the header stays usable, navigating (path change) or "Try again" clears it. React-only: the Angular
  apps have no counterpart.
- Forms: plain `useState` model + the model file's `validate*` (errors show once a field was left, all after submit).
  MUI `TextField` (`select` + `multiple` for the references).
- Page titles: React 19 `<title>` in the page component.
- Components are function components (except the error boundary, which must be a class); a `.tsx` file exports
  components only (react-refresh rule), helpers go into `.ts`.

## Auth

`shared/auth.ts`: `AuthSession` interface (`user()`, `subscribe`, `login`, `logout`, `token`), `AuthContext`
(default `StaticSession(null)`), `useUser()` (`useSyncExternalStore`), `canEdit`, `useCanEdit`. `LibrarianOnly`
(`shared/LibrarianOnly.tsx`) guards the `new`/`:key/edit` routes. `core/auth/keycloak-session.ts` = the Angular
session's logic (realm `booksmanagement`, public client `bm-ui`, PKCE, check-sso via `public/silent-check-sso.html`,
8 s start-up limit). The bearer token goes to `API_URL` requests only (`shared/http.ts`, `setTokenProvider` in main.tsx).

## Tests

Vitest + Testing Library (jsdom). `renderApp(path, user?)` renders the whole app in a `MemoryRouter` with a
`StaticSession`; `mockFetch({'GET /api/authors': {body}})` records the calls (unknown requests → 404). Query with
`findBy*` (lazy chunks; the async timeout is 5 s in `src/test/setup.ts`).

## Deployment

`Dockerfile` (context `frontend-spa-react/`): `npm ci` + `npm run build`, nginx serving `dist/` (`docker/nginx.conf`:
SPA fallback, no-cache for `index.html`/`config.js`, immutable `assets/`, security headers, gzip; `add_header` at server
level only). Like the other two UIs it is hosted **outside the API gateway**: `../docker-compose.yaml` publishes its nginx
at **http://localhost:4500** (`BM_REACT_HTTP_PORT`, network `bm-ui`), and the browser calls the APIs cross-origin at
`BM_API_URL` (`http://localhost:4200/api`, Traefik). Traefik's `api-cors` middleware and Keycloak's `bm-ui` client allow that
origin (`BM_REACT_ORIGIN`); a new request header must be added to `api-cors` (and to the Helm chart's). The chart does the
same with a NodePort Service (http://localhost:14500).
