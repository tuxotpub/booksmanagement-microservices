---
description: Review the current changes for missing symmetric changes (Java ⇄ Kotlin service, Angular SPA ⇄ React SPA ⇄ MFE, compose ⇄ Helm chart) and project conventions
argument-hint: "[git range, default: working tree vs HEAD]"
---

Scope: `$ARGUMENTS` (default: uncommitted changes, `git diff HEAD` + untracked files).

1. List the changed paths and group them: services, common, frontends, compose/traefik/keycloak/debezium, k8s/ci.
2. Launch in parallel, only the ones that apply, each with the scope and the list of changed files:
   - `service-parity-checker`, if a service or common changed;
   - `deployment-parity-checker`, if compose/traefik/keycloak/debezium/Dockerfiles or `k8s/` changed;
   - `conventions-reviewer`, if Java/Kotlin/SQL main code changed.
   Check for SPA ⇄ React ⇄ MFE gaps yourself: a changed file under `frontend-spa/src/app/features/<f>/` without the
   counterpart under `frontend-spa-react/src/features/<f>/` and `frontend-mfe/projects/*/src/app/features/<f>/`, or the other way round.
3. Merge their findings into one list, most important first: file:line, what's missing or wrong, the suggested fix.
   Drop duplicates. Don't apply fixes unless the user asks.
