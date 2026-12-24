---
name: add-setting
description: Checklist for adding (or renaming/removing) a configuration property of the services, from application.properties and the validated @ConfigurationProperties class in both services to the environment variable in docker compose and the Helm chart, tests and docs. Use whenever a value must become configurable or differ per environment.
argument-hint: "<booksmanager.property.name>: <type> = <default> [differs per environment?]"
---

# Add a configuration setting

Arguments: $ARGUMENTS

Read `.claude/rules/configuration.md` first: it holds the rules, this is the order of work.

1. **Is it a setting at all?** Fixed contracts (topic names, headers, column lengths) stay constants. If Boot already has a
   property for it (`spring.*`, `server.*`, `management.*`), set that one and skip steps 2 and 3.
2. **Properties class** in the `config` package of **both** services (Java record / Kotlin data class): extend the class with the
   fitting prefix (`OutboxRelayProperties`, `MessagingProperties`), else add a new `booksmanager.<area>` one, registered with
   `@EnableConfigurationProperties` on the configuration that uses it. Constraint (Kotlin: `@field:`), `@DefaultValue`,
   `Duration` for times, a doc line per property.
3. **Use it** through the injected properties class. Pass plain values on to adapters (as `OutboxRelayConfig` does with
   `sendTimeout`), so they don't depend on `config`. No `@Value`.
4. **`application.properties`** of both services: the prod-like value with a comment saying what it does and what to watch when
   changing it (e.g. a relation to another timeout).
5. **Profiles:** only what differs goes into `application-<dev|stage|prod>.properties`, test values into
   `src/test/resources/application-test.properties`.
6. **Environment variable, only if it is set from outside:** `${NAME:default}` in the properties file. Without a placeholder,
   Boot's relaxed binding already accepts e.g. `BOOKSMANAGER_OUTBOX_RELAY_INTERVAL`.
   - Compose: `environment` of **both** services in `docker-compose.yaml`, only if the stack needs another value than the default.
   - Chart: `templates/services.yaml` for a value the chart derives, else `services.env` / `services.instances.<name>.env` in
     `values.yaml`. Then regenerate `k8s/helm/booksmanagement.yaml` with the command in its header and keep the header.
   - Secret: no default outside `application-dev.properties`; in the chart from a Secret (`secretKeyRef`), like `DATASOURCE_PASSWORD`.
   - Required without a default? The AOT training run in both Dockerfiles starts the application too and needs a value there.
7. **Tests** in both services: the behaviour that depends on it (e.g. `OutboxRelayConfigTest` with `ApplicationContextRunner` and
   `withPropertyValues`), and a rejected invalid value if the constraint matters.
8. **Docs:** skill `sync-docs` (row "setting").
9. **Verify:** `./mvnw -pl author-service,publication-service -am verify`, then the style check (root `CLAUDE.md`). If compose or the
   chart changed: `docker compose config -q` and `python3 ci/check-charts.py`.

Renaming or removing: search the old name **and** its environment variable form in the whole repository, including `k8s/`,
the Dockerfiles and the docs.
