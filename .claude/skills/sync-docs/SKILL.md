---
name: sync-docs
description: Bring the documentation (readme, technical reference, arc42 chapters and PlantUML diagrams, k8s README, CLAUDE.md and .claude/rules) in line with a code, configuration or deployment change. Use after such a change, before committing it, or when asked whether the docs are up to date.
argument-hint: "[git range, default: working tree vs HEAD]"
---

# Sync the documentation with a change

Scope: `$ARGUMENTS` (default: `git diff HEAD` + untracked files).

1. List the changed paths and find the matching rows. A change can match several.

   Short names: *tech* = `docs/technical-reference.md`, *05* … *12* = `docs/arc42/chapters/<nn>_*.adoc`, *puml* = `docs/arc42/diagrams/`.

   | Change | Check |
   |---|---|
   | field, data model | *tech* "Data model", *puml* `class-domain`, readme "Add a new field" |
   | endpoint, paging, errors | *tech* "Paged lists", *08* "Error handling" |
   | saga, topics, outbox, relay | *tech* "Reference sync", "Reply relay settings", "Dead-letter topic"; *06*, *08* "Messaging"; *puml* `seq-saga`, `seq-dead-letter`, `state-reference-status` |
   | class or component of a service or of common | *05*, *puml* `c4-03-components-<service>` |
   | setting | *tech* (the section of its topic, "Run" for the environments), *08* if it is a concept |
   | container | readme (start options, URLs), *tech* "Run", `k8s/README.md` "How the chart maps compose", *05* Level 1, *07*, *puml* `c4-02-containers`, `c4-04-deployment` |
   | Kubernetes, CI, Argo CD | `k8s/README.md`, *07* |
   | security, sign-in | *tech* "Sign-in", *08* "Security" |
   | logging, metrics, traces | *tech* "Observability", *08* "Logging and observability", readme "See what the services do" |
   | UI | readme "Option C", *08* "UI architecture" |
   | tests, tools, versions | readme "Tools you need", "Run the tests", *08* "Testing" |
   | design decision with a real alternative | *09*: a new ADR |
   | `CLAUDE.md` files, anything in `.claude/` | `docs/claude-code-handbook.md` (lists, "Applied here", worked examples), the lists at the end of the root `CLAUDE.md` |
   | convention, command, pitfall for Claude | root `CLAUDE.md` if it applies everywhere, else the matching `.claude/rules/*.md` or nested `CLAUDE.md` |

2. **Search for what the table can't know:** `git grep` the old and new names (class, property, container, port, topic, version)
   in `*.md`, `*.adoc`, `*.puml`. Fix every statement the change made wrong.
3. **Check against the code, not against another document.** Copy names, ports and defaults from the source.
4. **Edit sparingly:**
   - Change only what the change affects. No rewording of correct text, no change log in the text ("now", "new").
   - Match the document: readme = beginner-friendly, *tech* = precise reference, arc42 = AsciiDoc, short.
   - State a fact in one place and link to it from the others.
   - Never rewrite an accepted ADR: add a new one and put a `NOTE: Superseded by ADR-<n>` into the old one.
   - `docs/arc42/build/` is generated and not in git: never edit it.
   - A repeated Claude rule stays out of the root `CLAUDE.md` if it only concerns one area.
5. **Check the result:** links and named files exist. If an `.adoc` or `.puml` changed, render it with
   `python3 docs/arc42/render.py` (needs asciidoctor or Docker) and look for errors; skip it with a note if neither is there.
6. Report: changed documents with one line each, and rows that matched but needed no change.
