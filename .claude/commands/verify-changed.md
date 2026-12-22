---
description: Build, test and lint everything touched by the current working-tree changes (Maven modules, frontends, charts)
allowed-tools: Bash(git status:*), Bash(git diff:*), Bash(./mvnw:*), Bash(npm:*), Bash(npx:*), Bash(python3 ci/check-charts.py:*), Read, Grep, Glob
---

1. `git status --porcelain` and `git diff --stat HEAD` → the changed paths.
2. Choose the checks:
   - `booksmanagement-common/` or the root `pom.xml` → `./mvnw verify` (everything).
   - otherwise for each changed service → `./mvnw -pl <services comma-separated> -am verify`.
   - `frontend-spa/` → `npm run lint && npm test && npm run build` there; `frontend-spa-react/`, `frontend-mfe/` → the same there
     (ESLint fails on errors: report them as failures).
   - `k8s/` → `python3 ci/check-charts.py` (needs helm; skip with a note if it is missing).
   - Only docs/`.claude`/compose files changed → say so and run nothing.
   - The Maven `verify` above also runs Checkstyle (Google Java Style, every Java module) and ktlint
     (publication-service). They only report, so a green build doesn't mean the style is clean: redirect the build output
     to a scratchpad file (`./mvnw … verify > <file> 2>&1`) and search it with the Grep tool for the changed
     `.java`/`.kt` files: Checkstyle lines are
     `[WARN] <absolute path>.java:<line>:<col>: <message> [<Check>]`, ktlint lines are
     `[ERROR] src/.../<file>.kt:<line>:<col>: <message>` (path relative to publication-service; printed twice, dedupe).
     Every finding in a changed file counts as a failure (style rule in CLAUDE.md, "Build & test"). Findings in
     unchanged files: only mention their count.
3. Run the independent checks, then report a short table: check | result | failing tests or lint errors (name + one-line
   reason). Then list the style findings in the changed files as failures to fix (file:line, message, rule; at most ~20,
   then a count), or "no style findings in changed files".
4. Point out symmetry gaps you notice from the diff: a change in only one of the two services, a DTO change without the
   frontends, a compose change without the chart (see "Change symmetry" in CLAUDE.md). Don't fix anything unless asked.
