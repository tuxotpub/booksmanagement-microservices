# Books Manager UI (micro-frontends)

Angular 22 micro-frontends (Native Federation): a **shell** host loads the **authors** and **publications**
remotes at runtime. Each remote has a list page, a detail page and a create/edit form.

```bash
npm install
npm run start:all     # http://localhost:4200 (remotes on :4201 and :4202); needs the services on :8081/:8082
npm run start:gateway # the same with the backend of docker compose: BM_HTTP_PORT=4280 docker compose up -d
npm test
npm run build
```

With docker, from the repository root: `docker compose up -d --build`, then http://localhost:4300. The shell's nginx also
serves the remotes under `/mfe/<name>/`; the APIs are called cross-origin on http://localhost:4200/api (the gateway).

See [CLAUDE.md](CLAUDE.md) for the architecture and conventions.
