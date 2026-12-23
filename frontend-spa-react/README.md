# frontend-spa-react

The Books Manager web UI in **React 19 + Material UI 9** (Vite, React Router, TanStack Query). Same pages and API as
the Angular SPA in `../frontend-spa/`.

```bash
npm install
npm start        # http://localhost:4200, proxies /api to the services on :8081 / :8082
npm run start:gateway # the same with the backend of docker compose: BM_HTTP_PORT=4280 docker compose up -d
npm test
npm run lint
npm run build    # dist/
```

With docker compose (`docker compose up -d --build` in the repository root) it runs at
**http://localhost:4500** and calls the APIs through the gateway on http://localhost:4200/api. Sign in with the demo librarian
`librarian@bm.local` / `librarian`.

Keycloak imports its realm on the first start only: if your Keycloak volume predates this app, add
`http://localhost:4500/*` to the `bm-ui` client's redirect URIs (and the origin to its web origins) in the admin
console, or recreate the Keycloak database.
