# Books Manager UI (SPA)

One Angular 22 single-page app with an **authors** and a **publications** feature, each with a list page, a detail
page and a create/edit form. The same UI as micro-frontends is in `../frontend-mfe/`.

```bash
npm install
npm start             # http://localhost:4200; needs the services on :8081/:8082
npm run start:gateway # the same with the backend of docker compose: BM_HTTP_PORT=4280 docker compose up -d
npm test
npm run build
```

With docker: `docker compose up -d --build` from the repository root, then http://localhost:4400
(it calls the APIs cross-origin through the gateway on http://localhost:4200/api; the micro-frontend variant
`../frontend-mfe/` runs on http://localhost:4300, the React variant `../frontend-spa-react/` on http://localhost:4500).

See [CLAUDE.md](CLAUDE.md) for the architecture and conventions.
