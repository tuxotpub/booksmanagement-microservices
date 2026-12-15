---
description: Build and test everything touched by the current working-tree changes (Maven modules, frontends, charts)
allowed-tools: Bash(git status:*), Bash(git diff:*), Bash(./mvnw:*), Bash(npm:*), Bash(npx:*), Bash(python3 ci/check-charts.py:*), Read, Grep, Glob
---

1. `git status --porcelain` and `git diff --stat HEAD` → the changed paths.
2. Choose the checks:
   - `booksmanagement-common/` or `publication-grpc-api/` or the root `pom.xml` → `./mvnw verify` (everything).
   - otherwise for each changed service → `./mvnw -pl <services comma-separated> -am verify`.
   - `frontend-spa/` → `npm test && npm run build` there; `frontend-mfe/` → the same there.
   - `k8s/` → `python3 ci/check-charts.py` (needs helm; skip with a note if it is missing).
   - Only docs/`.claude`/compose files changed → say so and run nothing.
3. Run the independent checks, then report a short table: check | result | failing tests (name + one-line reason).
4. Point out symmetry gaps you notice from the diff: a change in only one of the two services, a DTO change without the
   frontends, a compose change without the chart (see "Change symmetry" in CLAUDE.md). Don't fix anything unless asked.
