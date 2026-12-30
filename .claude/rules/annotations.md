---
paths:
  - "**/*.java"
  - "**/*.kt"
---

# Annotations

The rule itself is in the root `CLAUDE.md` ("Annotation-driven first"). Details:

- **Annotation over programmatic API:** `@Transactional` over `TransactionTemplate`, `@Scheduled` over
  `SchedulingConfigurer`/`addFixedDelayTask`, `@KafkaListener` over a hand-built listener container. Write it in code only
  when no annotation can express it, and say why in a comment. Also `@Cacheable`/`@CacheEvict` over `CacheManager`,
  `@DomainEvents` over `ApplicationEventPublisher` for events of an entity.
- **Spring over any other library:** Spring's `@Transactional` over `jakarta.transaction.Transactional`,
  `@Autowired`/`@Qualifier` over `@Inject`/`@Named`, Spring Data's `@CreatedDate`/`@LastModifiedDate` over Hibernate's
  `@CreationTimestamp`/`@UpdateTimestamp` (see `BaseEntity`).
- **JPA over Hibernate** (`org.hibernate.annotations`) in entities. Use a Hibernate annotation only for what JPA lacks, e.g.
  `@NaturalId`, Envers' `@Audited`.
- **The layer rules still hold:** `domain` stays free of framework annotations (Java: Lombok only), `application` uses only
  `@Service`/`@Transactional`, common has no `@Component`.
- **Correlation id outside HTTP:** common's `@CorrelationId` over `MDC.put`/`MDC.putCloseable`.
- **Proxy pitfall:** `@Transactional`, `@Retryable`, `@Async` and `@CorrelationId` have no effect on calls within the same class. Put the
  method in a bean of its own (like `OutboxRowSender` and `OutboxRowDelivery`).
