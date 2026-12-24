---
paths:
  - "**/resources/application*.properties"
  - "**/config/**"
---

# Externalized configuration

The rule itself is in the root `CLAUDE.md` ("Externalized configuration first"). Details:

- **What to externalize:** URLs, timeouts, intervals, limits, retries, feature switches.
- **What stays a constant:** fixed contracts, where a change in one place would break something: topic names shared by both
  services, header names, column lengths. Don't make a value configurable before someone needs to change it (e.g.
  `BATCH_SIZE` in `OutboxRelay`).
- **Boot's own property first:** use an existing `spring.*`, `server.*`, `management.*` property before writing a bean or
  inventing a property.
- **Own settings are `booksmanager.*`**, bound by a `@Validated` `@ConfigurationProperties` class (Java record / Kotlin data
  class) in the service's `config` package, with constraints, `@DefaultValue`s and `Duration` for times. Examples:
  `OutboxRelayProperties`, `MessagingProperties`. No `@Value`.
- **Reading a property directly** is fine only where an annotation needs it: `@Scheduled(fixedDelayString = "${…}")`,
  `@ConditionalOnBooleanProperty`. Bind it in the properties class too, for validation and metadata.
- **Profiles:** shared, prod-like values in `application.properties`, only the differences in
  `application-<dev|stage|prod>.properties`, test values in `application-test.properties`.
- **Values from outside** come as environment variables (`${KAFKA_BOOTSTRAP_SERVERS:…}`). A new one usually also goes into
  `docker-compose.yaml` and the Helm chart.
- **Secrets** come only from environment variables. A default value for one is allowed only in `application-dev.properties`.
- **Format:** `.properties`, never `application.yml` (with both, `.properties` silently wins).
- Both services have the same properties: change them in both.
