# Books Manager UI (SPA)

One Angular 22 single-page app with an **authors** and a **publications** feature, each with a list page, a detail
page and a create/edit form. The same UI as micro-frontends is in `../frontend-mfe/`.

```bash
npm install
npm start             # http://localhost:4200; needs the services on :8081/:8082
npm test
npm run build
```

With docker: `docker compose up -d --build` from the repository root, then http://localhost:4200
(served behind the API gateway, Traefik, on the same origin as the APIs; the micro-frontend variant
`../frontend-mfe/` runs on http://localhost:4300).

See [CLAUDE.md](CLAUDE.md) for the architecture and conventions.
