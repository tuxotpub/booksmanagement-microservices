---
paths:
  - "**/*.java"
  - "**/*.kt"
  - "frontend-*/**/*.ts"
  - "frontend-*/**/*.tsx"
  - "frontend-*/**/*.html"
---

# Code style

The rules themselves are in the root `CLAUDE.md` ("Build & test"). Details:

## Tools

| Code | Tool and style | Runs in | Findings |
|---|---|---|---|
| Java (every module, main and test) | Checkstyle, Google Java Style (`google_checks.xml`), generated sources excluded | `validate` phase | report only |
| Kotlin (publication-service) | ktlint, `ktlint_code_style = android_studio` in the root `.editorconfig` (Google's Android Kotlin style) | `verify` phase | report only |
| Frontends | ESLint (angular-eslint; typescript-eslint in the React SPA) | `npm run lint`, CI | errors fail |

## Checking a change

Write new code in the module's style from the start, then run the matching check and fix every finding in the files you
touched. A green Maven build proves nothing, because Checkstyle and ktlint only report:

- **Java:** `./mvnw -pl <module> validate` → no Checkstyle `[WARN]` lines (`e2e-tests` also needs `-Pe2e`, `load-tests` `-Pload`).
- **Kotlin:** `./mvnw -pl publication-service ktlint:format`, then
  `./mvnw -pl publication-service ktlint:check@ktlint-check` → no `[ERROR]` lines. `format` can't break long strings and
  comments: do that by hand, and tidy awkward breaks.
- **Frontends:** `npm run lint` in each frontend you changed.
- `/verify-changed` runs all of them for the changed files.

## Line breaks (Java and Kotlin)

- The maximum is 100 characters including indentation: Checkstyle's `LineLength`, the same in ktlint's `android_studio` style.
- A statement, signature, call or expression that fits stays on one line. Break only when the line would be longer, or when
  Checkstyle or ktlint requires the break.
- If you must break, use as few lines as the style allows.
