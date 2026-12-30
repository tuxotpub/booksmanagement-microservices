# booksmanagement-common (Java + Lombok)

Shared by both services. Deliberately **no** generic base repositories, services or controllers.

- `BaseEntity<ID>`: generic identity id + audit timestamps (Spring Data `@CreatedDate`/`@LastModifiedDate`, enabled by
  `@EnableJpaAuditing` in the auto-configuration), `@Audited`.
- `RestResponseExceptionHandler` + `ApiProblems`: error responses (`.claude/rules/web-api.md`).
- `paging/PageQuery`/`SortOrder`/`PageResult`: records used by the application ports. This package imports nothing but the
  JDK (no Spring Data types in the application layer). `web/PageDto` + `web/SortParameter`: the HTTP side.
- `LogAop`: DEBUG trace of the application services.
- `CorrelationIdFilter`: `X-Request-Id`, MDC `correlationId`. `@CorrelationId` + `CorrelationIdAop`: the same MDC key for
  methods outside HTTP (Kafka listeners, outbox relay), the id as a SpEL expression over the parameters.
- `src/main/resources/logback-spring.xml`: console appender of both services, readable pattern or JSON
  (`logging.structured.format.console`).
- `observability/ActuatorObservationPredicate` (no spans/metrics for `/actuator/**`) and `HistogramBucketsMeterFilter`
  (explicit buckets for every timer/summary: p95 panels, and Fluent Bit rejects histograms without). Brings
  `spring-boot-starter-opentelemetry` (traces, metrics; logs go to stdout).
- `datasource/ReadOnlyRoutingDataSource` + `ReadReplicaProperties`: the optional read replica (`.claude/rules/persistence.md`).
- `security/ApiSecurity` + `KeycloakJwtAuthenticationConverter`: resource server (`.claude/rules/web-api.md`).

**Registration:** nothing scans this module. Don't annotate classes here with `@Component`. Shared beans are declared
in the auto-configuration `common/autoconfigure/BooksManagementAutoConfiguration`, listed in
`META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`. Each bean backs off with
`@ConditionalOnMissingBean`. Exception: `ReadReplicaAutoConfiguration` is a class of its own, because it must run before Boot's
`DataSourceAutoConfiguration` and only with `booksmanager.datasource.replica.enabled=true`. `CorrelationIdFilter` is registered as a first-in-chain `FilterRegistrationBean`.
Register new shared beans there.

Logging: Lombok `@Slf4j`. A change here affects both services: build and test both
(`./mvnw -pl author-service,publication-service -am verify`).
