---
description: Run the Playwright E2E tests (they start or reuse the compose stack) and summarize
argument-hint: "[spa|mfe] [kind|staging] [test method]"
allowed-tools: Bash(docker compose:*), Bash(docker ps:*), Bash(./mvnw:*), Bash(curl:*), Read, Glob
---

Arguments: `$ARGUMENTS` (UI under test: `spa` (default) or `mfe`; target: local compose stack (default), `kind` or `staging`; optional test method of `BooksManagementIT`).

1. `docker compose ps -a --format '{{.Service}} {{.Status}}'`. If services are missing or unhealthy, ask before going on:
   the test run builds the images and starts the stack itself (`spring-boot-docker-compose`), which takes minutes.
2. Run `./mvnw -Pe2e -pl e2e-tests verify` (+ `-Dit.test='BooksManagementIT#<method>'` if a method is given). For `mfe` add
   `-De2e.base-url=http://localhost:4300 -Dspring.docker.compose.start.arguments=--build,traefik,keycloak,author-service,publication-service,connect-init,frontend-spa,shell,authors-mfe,publications-mfe`.
   For `kind` or `staging` skip step 1 and add `-Dspring.profiles.active=<target>`: nothing is started, the target must be
   running. `staging` needs `E2E_STAGING_HOST` (ask for it if unset). `mfe` there only needs `-De2e.base-url` (kind:
   http://localhost:14300, staging: `http://<host>:4300`).
3. If the stack doesn't start, show `docker compose logs --tail=50 <service>` of the failed service.
4. Report pass/fail per test. On failure, name the trace in `e2e-tests/target/playwright-traces/` (open it with
   `npx playwright show-trace <zip>`) and the likely cause (selector vs. saga timing vs. backend error, from the service logs).
5. Leave the stack running.
