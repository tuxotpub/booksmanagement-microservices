# Claude Code in this repository – a small handbook

What the Claude files in this repository do, when they are loaded, how we apply them here, and where a new instruction
belongs. The rules themselves are not repeated here: open the linked files.

- [The short version](#the-short-version) and [what is in Claude's context](#what-is-in-claudes-context-and-when): how it works
- [Why this repository needs it](#why-this-repository-needs-it) and [What we have](#what-we-have): how it is applied, file by file
- [Worked examples](#worked-examples): the parts working together on typical tasks
- [Memory](#memory), [Where does a new instruction go?](#where-does-a-new-instruction-go)

## The short version

| Part | Purpose | Lives in | Started or loaded by |
|---|---|---|---|
| **CLAUDE.md** | what always applies | root and module folders | session start (root), reading a file in that folder (nested) |
| **Rule** | how things must be in one area | `.claude/rules/` | reading a file that matches its `paths:` |
| **Skill** | how to do a task, step by step | `.claude/skills/<name>/SKILL.md` | Claude, when the task fits, or you with `/<name>` |
| **Command** | an action on demand | `.claude/commands/` | you, with `/<name>` |
| **Agent** | a separate Claude with one narrow job | `.claude/agents/` | your request, a command, or Claude itself |
| **Hook** | a script that runs on an event | `.claude/hooks/`, registered in `.claude/settings.json` | the event, without Claude deciding |

Everything except hooks is an instruction: Claude normally follows it but can miss it. Only a hook can block something.

## What is in Claude's context, and when

| When | What is added |
|---|---|
| Session start | the root `CLAUDE.md`; names and descriptions of skills, commands and agents; the list of saved memories |
| You write a message | the message |
| Claude reads a file | the file, the rules whose `paths:` match, the nested `CLAUDE.md` of its folder |
| A skill or command starts | its full text |
| An agent runs | only its final report |

- **Chat is not written to `CLAUDE.md`.** It is gone after the session. To keep something, say "add a rule" (a file in the
  repository, for everyone) or "remember this" (Claude's memory, for you only).
- Rules load through Claude Code's own file-reading tool. A file read with a shell command such as `cat` may not trigger them,
  so the root `CLAUDE.md` also names every rule file.
- `/memory` shows which instruction files are loaded.

## Why this repository needs it

Most mistakes here are not wrong code but **forgotten counterparts**. The Claude files are built around that:

| What must stay in step | Rule | Help while working | Check afterwards |
|---|---|---|---|
| author-service (Java) ⇄ publication-service (Kotlin) | "Change symmetry" in `CLAUDE.md` | skill `mirror-change`, reminder hook | agent `service-parity-checker` |
| REST DTOs ⇄ the three frontends | "Change symmetry", `web-api.md` | skill `add-field`, reminder hook | `/check-parity` (compares the frontends itself) |
| compose ⇄ Helm chart | `deployment.md`, `kubernetes-ci.md` | skill `add-container`, reminder hook | agent `deployment-parity-checker` |
| GitHub ⇄ GitLab pipeline | `kubernetes-ci.md` | reminder hook | agent `deployment-parity-checker` |
| table ⇄ its `bm_aud` audit table | `persistence.md` | skill `flyway-migration`, reminder hook | agent `conventions-reviewer` |
| code ⇄ documentation and its diagrams | – | skill `sync-docs` | `docs/arc42/render.py check` (pictures only, also run by CI) |
| Claude files ⇄ this handbook | end of `CLAUDE.md` | skill `sync-docs` | – |

### One topic, several layers: "no new migration files"

Until the product is productive, schema changes go into `V1__init_schema.sql`. This one decision shows what each part is for:

1. **`CLAUDE.md`** states it in two sentences, so Claude knows it before planning.
2. **`persistence.md`** explains the consequence: databases that ran the old `V1` must be recreated.
3. **`flyway-migration`** turns it into steps: change the table, its `_aud` table, the entity, then test.
4. **`conventions-reviewer`** looks for violations in a finished change.
5. **`protect-migrations.py`** refuses a `V2__…` file, even if all of the above was missed.

Most rules need only the first one or two layers. The hook exists because a mistake here is expensive.

## What we have

### CLAUDE.md files

The [root file](../CLAUDE.md) holds the build commands, the architecture and the project-wide rules. Module files:
[author-service](../author-service/CLAUDE.md), [publication-service](../publication-service/CLAUDE.md),
[booksmanagement-common](../booksmanagement-common/CLAUDE.md), [frontend-spa](../frontend-spa/CLAUDE.md),
[frontend-spa-react](../frontend-spa-react/CLAUDE.md), [frontend-mfe](../frontend-mfe/CLAUDE.md).

**Applied here:** the module files hold what is true for one language or framework only. The two services do the same things, so
their shared rules are in the root file and in `.claude/rules/`, and their own files list just the idioms: records, Lombok and
MapStruct for Java, extension functions and compiler plugins for Kotlin.

### Rules

All of them have a `paths:` header, so none loads at session start. A rule without that header would.

| Rule | Loaded for (short) |
|---|---|
| [annotations](../.claude/rules/annotations.md) | all Java and Kotlin files |
| [code-style](../.claude/rules/code-style.md) | all Java and Kotlin files, frontend sources |
| [configuration](../.claude/rules/configuration.md) | `application*.properties`, `config` packages |
| [web-api](../.claude/rules/web-api.md) | web adapters, common, security and OpenAPI config, Keycloak |
| [persistence](../.claude/rules/persistence.md) | persistence adapters, migrations, `data.sql`, application properties |
| [messaging](../.claude/rules/messaging.md) | domain, application, messaging adapters, Kafka and relay config, Debezium |
| [testing](../.claude/rules/testing.md) | `src/test`, `e2e-tests`, `load-tests` |
| [deployment](../.claude/rules/deployment.md) | Dockerfiles, compose, Traefik, Keycloak, Debezium, observability, Jenkinsfile |
| [kubernetes-ci](../.claude/rules/kubernetes-ci.md) | `k8s/`, `ci/`, the pipelines, `docker-compose.ci.yaml`, `certs/` |

**Applied here:** the rules follow the layers of the hexagonal architecture and the deployment, and `annotations` and
`code-style` apply to all Java and Kotlin code. So a file usually loads two to four of them:

| Claude reads | Rules that load |
|---|---|
| `author-service/…/persistence/AuthorEntity.java` | annotations, code-style, persistence |
| `author-service/…/inbound/web/AuthorDto.java` | annotations, code-style, web-api |
| `author-service/…/config/OutboxRelayConfig.java` | annotations, code-style, configuration, messaging |
| `author-service/src/main/resources/application.properties` | configuration, persistence |
| `docker-compose.yaml` | deployment |
| `k8s/helm/booksmanagement/values.yaml` | kubernetes-ci |

In the services, the module's own `CLAUDE.md` comes on top.

The header looks like this. `**` stands for any folders, `*` for any characters within one name:

```yaml
---
paths:
  - "**/*.java"
  - "**/*.kt"
---
```

### Skills

| Skill | Use it to |
|---|---|
| [`/add-field`](../.claude/skills/add-field/SKILL.md) | add a field to an author or publication, from the database to the three UIs |
| [`/add-list-endpoint`](../.claude/skills/add-list-endpoint/SKILL.md) | add a paged list endpoint |
| [`/flyway-migration`](../.claude/skills/flyway-migration/SKILL.md) | change the database schema |
| [`/mirror-change`](../.claude/skills/mirror-change/SKILL.md) | carry a change over to the other service |
| [`/add-setting`](../.claude/skills/add-setting/SKILL.md) | add a configuration property |
| [`/add-container`](../.claude/skills/add-container/SKILL.md) | add a container to compose and the Helm chart |
| [`/sync-docs`](../.claude/skills/sync-docs/SKILL.md) | bring the documentation in line with a change |

**Applied here:** the skills are checklists for changes that touch many places. They point to each other instead of repeating
steps: `add-field` uses `flyway-migration` for the schema, `add-container` and `add-setting` end with `sync-docs`. They point to
the rules for the "how". `mirror-change` also holds the translation table between the Java and Kotlin idioms.

### Commands

| Command | Does |
|---|---|
| [`/test [module] [Class[#method]]`](../.claude/commands/test.md) | runs the matching tests |
| [`/verify-changed`](../.claude/commands/verify-changed.md) | builds, tests and lints what you changed |
| [`/check-parity [git range]`](../.claude/commands/check-parity.md) | reviews symmetry and conventions with the agents below; fixes nothing |
| [`/e2e [spa\|mfe] [kind\|staging] [test]`](../.claude/commands/e2e.md) | starts the compose stack and runs the Playwright tests against it, or against the running kind cluster or staging server |

Commands and skills are nearly the same: the text after the name replaces `$ARGUMENTS`. A skill has its own folder and can
bring scripts or templates. Prefer a skill for new ones.

**Applied here:** the commands hide details that are easy to get wrong. `/test` picks surefire for `*Test` and failsafe for `*IT`.
`/verify-changed` also searches the build log for Checkstyle and ktlint findings, because those don't fail the build.

### Agents

| Agent | Question it answers |
|---|---|
| [`service-parity-checker`](../.claude/agents/service-parity-checker.md) | Did the change reach the other service too? |
| [`deployment-parity-checker`](../.claude/agents/deployment-parity-checker.md) | Do compose and the chart match, and the two pipelines? |
| [`conventions-reviewer`](../.claude/agents/conventions-reviewer.md) | Does the backend code follow the project's rules? |

An agent starts with an empty conversation: it knows its own file and the task it is given, not the chat. It reads many files
without filling your conversation, but it starts from zero, which costs time and tokens. Ours have no edit tools and only
report. Whether Claude starts one on its own depends on the session; `/check-parity` is the sure way.

**Applied here:** `/check-parity` starts only the agents that fit the changed files. Each agent knows the intended differences,
e.g. MapStruct exists only in author-service, so it doesn't report them as gaps.

They don't look for bugs or security problems: Claude Code's built-in `/code-review` and `/security-review` do.

### Hooks

| Hook | Event | Does |
|---|---|---|
| [`session-jdk.sh`](../.claude/hooks/session-jdk.sh) | session start | points Maven to a JDK 25 if the default Java is older |
| [`protect-migrations.py`](../.claude/hooks/protect-migrations.py) | before a file edit | **blocks** new migration files (only `V1` until the product is productive) |
| [`symmetry-reminders.py`](../.claude/hooks/symmetry-reminders.py) | after a file edit | reminds Claude of the counterpart, once per topic and session |

**Applied here:** one hook prepares, one blocks, one reminds. The reminders cover the pairs in
[Why this repository needs it](#why-this-repository-needs-it), plus the Kafka message format, which both services must be able to
read. When the product goes live, set `PRODUCTIVE = True` in `protect-migrations.py`: it then protects applied migrations and
allows new ones.

The two edit hooks react to Claude's edit tools only, not to files changed by a shell command.

[`settings.json`](../.claude/settings.json) registers the hooks and lists the commands Claude may run without asking.

## Worked examples

### Add `birthDate` to the author

You: `/add-field author-service Author.birthDate: LocalDate`

1. The skill loads and gives the order: domain, DTO, mapping, entity, schema, tests, frontends, docs.
2. Reading the files loads `author-service/CLAUDE.md`, `web-api.md`, `persistence.md`, `messaging.md`, `annotations.md` and
   `code-style.md`. From them Claude knows, for example, that the domain class stays free of framework annotations.
3. For the schema it follows `flyway-migration`: `bm.author` **and** `bm_aud.author_aud`, both in `V1`.
4. After the DTO edit, the hook reminds it of the three frontends.
5. The skill asks whether publication-service copies this field. If so, the Kafka messages and its copy change too.
6. You: `/verify-changed`, then `/check-parity`.

### Make the relay batch size configurable

Today it is the constant `BATCH_SIZE` in `OutboxRelay`. You: "make the relay batch size configurable".

1. The task fits `add-setting`. `configuration.md` says where it belongs: `OutboxRelayProperties`, prefix
   `booksmanager.outbox.relay`, with a constraint and a default.
2. The value is passed to `OutboxRelay` by `OutboxRelayConfig`, so the adapter doesn't depend on `config`.
3. Both services change, in the Java and in the Kotlin idiom.
4. No environment variable in compose or the chart: the default is right for every environment.
5. Tests in both services, then `sync-docs` finds "Reply relay settings" in the technical reference.

### Add a MinIO container

You: `/add-container minio minio/minio:<version> storage for cover images`

1. The skill first asks who talks to it. That decides the compose networks and the chart's network policy.
2. Compose: pinned version, limits, healthcheck. Chart: the same version and memory limit, a template, an allow rule.
3. Checks: `docker compose config -q` and `python3 ci/check-charts.py`.
4. You: `/check-parity`, which starts `deployment-parity-checker`.

### Turn a preference into a rule

You: "make annotation-driven development first class, Spring's annotations before others, JPA's before Hibernate's".

1. It applies to every module, so the rule went into the root `CLAUDE.md`, and its examples and exceptions into
   `annotations.md`.
2. The existing code was compared with it: `BaseEntity` still used Hibernate's `@CreationTimestamp`/`@UpdateTimestamp` and was
   switched to Spring Data's `@CreatedDate`/`@LastModifiedDate`, with a new test in each service.

A new rule is worth such a check: code that contradicts it is an example Claude may copy.

## Memory

Claude can also keep memories: short notes from earlier sessions. The chat is gone when a session ends, memories stay. They
are saved per account and repository on Anthropic's servers, not in Git. So your teammates don't see yours, and memories of
your other repositories don't show up here.

At session start Claude gets only the list, with a short description of each memory. It opens the full text when one matters for
the task, much like a skill.

| | Memory | `CLAUDE.md` and rules |
|---|---|---|
| Who gets it | only you | everyone with the repository |
| Where | Anthropic's servers | files in Git |
| Good for | your preferences, facts about your machine | project conventions |
| How to add | "remember this" | "add a rule" |

- See them: ask "what do you remember?".
- Remove one: ask Claude to forget it.
- A convention that everyone must follow belongs in a file, not in a memory.

## Where does a new instruction go?

| You want to say | Put it in |
|---|---|
| "Always …" or "never …", everywhere | root `CLAUDE.md`, in a few lines |
| "Always …" or "never …", in one area | a rule with `paths:`, or the module's `CLAUDE.md` |
| "To do X, follow these steps" | a skill |
| "Check X and report" | an existing agent's checklist, else a new agent |
| "This must be impossible" | a hook |
| "I personally prefer …" | Claude's memory ("remember this") |

A longer rule can be split: the rule itself in the root `CLAUDE.md`, examples and exceptions in a rule file. "Annotation-driven
first", "Externalized configuration first" and the two style rules in "Build & test" work this way.

This handbook changes together with the files it describes: whoever adds, renames, removes or repurposes one of them, or changes
code that an example here names, updates it in the same change. The root `CLAUDE.md` holds this as a rule for Claude, and
`/sync-docs` checks it.
