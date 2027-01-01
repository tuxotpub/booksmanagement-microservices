---
description: Run tests of one module, class or method with the right Maven invocation (surefire for *Test, failsafe for *IT/*TestIT)
argument-hint: "[module] [TestClass[#method]]"
allowed-tools: Bash(./mvnw:*), Read, Grep, Glob
---

Run the tests described by: `$ARGUMENTS`

- No module given: infer it from the test class (find it under `*/src/test`) or, without a class, from `git status`
  (changed modules; `booksmanagement-common` changes → both services). Nothing changed → `./mvnw verify`.
- Unit test (`*Test`): `./mvnw -pl <module> -am test -Dtest='<Class>[#method]' -Dsurefire.failIfNoSpecifiedTests=false`
- Integration test (`*IT`, `*TestIT`): `./mvnw -pl <module> -am verify -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false -Dit.test='<Class>'`
- Whole module: `./mvnw -pl <module> -am verify`
- `e2e-tests` → tell the user to use `/e2e` instead (starts the compose stack).
- `load-tests` → not a test of this command: it needs a running stack (`.claude/rules/testing.md`).
- Frontend spec (`*.spec.ts`): `npx ng test --watch=false --include '**/<file>'` in `frontend-spa/` or the matching `frontend-mfe/` project.

Use `-q` and show only the failing tests with their assertion message and the relevant stack frames. If the build fails
with "release version 25 not supported", JAVA_HOME is not a JDK 25 (see CLAUDE.md). Don't change code unless asked.
