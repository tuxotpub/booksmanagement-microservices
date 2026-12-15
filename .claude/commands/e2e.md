---
description: Start (or reuse) the compose stack, wait until it is healthy, run the Playwright E2E tests and summarize
argument-hint: "[spa|mfe] [test method]"
allowed-tools: Bash(docker compose:*), Bash(docker ps:*), Bash(./mvnw:*), Bash(curl:*), Read, Glob
---

Arguments: `$ARGUMENTS` (UI under test: `spa` (default) or `mfe`; optional test method of `BooksManagementIT`).

1. `docker compose ps --format '{{.Service}} {{.Health}}'`. If services are missing or unhealthy, ask before running
   `docker compose up -d --build` (it rebuilds images and takes minutes). For `mfe`, also
   `docker compose -f docker-compose.mfe.yaml up -d --build`.
2. Wait until `author-service`, `publication-service`, `keycloak`, `connect-init` (exited 0) and the UI are ready
   (poll `docker compose ps` every 10 s, at most 5 min; on failure show `docker compose logs --tail=50 <service>`).
3. Run `./mvnw -Pe2e -pl e2e-tests verify` (+ `-De2e.base-url=http://localhost:4300` for `mfe`,
   + `-Dit.test='BooksManagementIT#<method>'` if a method is given).
4. Report pass/fail per test. On failure, name the trace in `e2e-tests/target/playwright-traces/` (open it with
   `npx playwright show-trace <zip>`) and the likely cause (selector vs. saga timing vs. backend error, from the service logs).
5. Leave the stack running.
