---
name: sync-docs
description: Bring the documentation (readme, technical reference, arc42 chapters, diagrams, k8s README, CLAUDE.md and .claude/rules) in line with a code, configuration or deployment change. Use after such a change, before committing it, or when asked whether the docs are up to date.
argument-hint: "[git range, default: working tree vs HEAD]"
---

# Sync the documentation with a change

Scope: `$ARGUMENTS` (default: `git diff HEAD` + untracked files).

1. List the changed paths and find the matching rows. A change can match several.

   Short names: *tech* = `technical-reference.md`, *05* … *12* = `arc42/chapters/<nn>_*.adoc`, *puml* = `arc42/diagrams/*.puml` (UML, PlantUML),
   *c4* = `arc42/diagrams/c4/workspace.dsl` (C4 model, Structurizr), *arch* = `arc42/diagrams/architecture/arch_*.py` (Diagrams).

   | Change | Check |
   |---|---|
   | field, data model | *tech* "Data model", *puml* `class-domain`, `er-data-model`, readme "Add a new field" |
   | endpoint, paging, errors | *tech* "Paged lists", *08* "Error handling" |
   | saga, topics, outbox, relay | *tech* "Reference sync", "Reply relay settings", "Dead-letter topic"; *06*, *08* "Messaging"; *puml* `seq-saga`, `seq-dead-letter`, `state-reference-status`; *arch* `arch_messaging` |
   | class or component of a service or of common | *05*, *c4* (components of the service), *puml* `class-hexagonal` |
   | setting | *tech* (the section of its topic, "Run" for the environments), *08* if it is a concept |
   | container | readme (start options, URLs), *tech* "Run", `k8s/README.md` "How the chart maps compose", *05* Level 1, *07*, *c4* (containers), *arch* `arch_compose`, `arch_kubernetes` (`arch_overview` if a newcomer must know it) |
   | Kubernetes, CI, Argo CD | `k8s/README.md`, *07*, *arch* `arch_kubernetes`, `arch_delivery` |
   | security, sign-in | *tech* "Sign-in", *08* "Security", *puml* `seq-sign-in` |
   | logs, metrics, traces of the services | *tech* "Observability of the services" (pattern and details), *08* "Logging and observability of the services", readme "See what the services do", `k8s/README.md` "Observability of the services", *arch* `arch_observability_services` |
   | metrics, logs, events of Kubernetes | *tech* "Observability of Kubernetes", *08* "Observability of Kubernetes", readme "See how the Kubernetes cluster is doing", `k8s/README.md` "Observability of Kubernetes", *arch* `arch_observability_kubernetes` |
   | UI | readme "Option C", *08* "UI architecture" |
   | tests, tools, versions | readme "Tools you need", "Run the tests", *08* "Testing" |
   | design decision with a real alternative | *09*: a new ADR |
   | `CLAUDE.md` files, anything in `.claude/` | `claude-code-handbook.md` (lists, "Applied here", worked examples), the lists at the end of the root `CLAUDE.md` |
   | convention, command, pitfall for Claude | root `CLAUDE.md` if it applies everywhere, else the matching `.claude/rules/*.md` or nested `CLAUDE.md` |

2. **Search for what the table can't know:** `git grep` the old and new names (class, property, container, port, topic, version)
   in `*.md`, `*.adoc`, `*.puml`, `*.dsl`, `arc42/**/*.py`. Fix every statement the change made wrong.
3. **Check against the code, not against another document.** Copy names, ports and defaults from the source.
4. **Edit sparingly:**
   - Change only what the change affects. No rewording of correct text, no change log in the text ("now", "new").
   - Match the document: readme = beginner-friendly, *tech* = precise reference, arc42 = AsciiDoc, short.
   - State a fact in one place and link to it from the others.
   - Never rewrite an accepted ADR: add a new one and put a `NOTE: Superseded by ADR-<n>` into the old one.
   - `arc42/build/` is generated and not in git: never edit it. `docs-images/` is generated too, but committed (Markdown shows it).
   - A new diagram: UML → PlantUML, C4 → the Structurizr model, architecture or deployment → Diagrams (ADR-14). In Markdown no
     drawings made of text: embed the picture from `docs-images/` (`render.py` copies it there; the diagram must also be in arc42).
   - A repeated Claude rule stays out of the root `CLAUDE.md` if it only concerns one area.
5. **Check the result:** links and named files exist. If an `.adoc` or anything in
   `arc42/diagrams/` changed, run `python3 arc42/render.py` (needs Docker), look at the changed pictures and
   keep the updated `docs-images/` in the change; the pipelines check it (`render.py check`). Without Docker: skip it with a note.
6. Report: changed documents with one line each, and rows that matched but needed no change.
