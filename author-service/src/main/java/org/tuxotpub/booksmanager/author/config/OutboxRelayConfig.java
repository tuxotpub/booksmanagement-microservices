package org.tuxotpub.booksmanager.author.config;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.transaction.support.TransactionOperations;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.OutboxRelay;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.ReplyOutboxJpaRepository;

/**
 * The {@link OutboxRelay} of the saga reply outbox (Kafka producer = Boot's {@code KafkaTemplate},
 * waiting up to {@link OutboxRelayProperties#sendTimeout()} per record), and its schedule ({@link
 * Scheduling}).
 */
@Configuration
@EnableConfigurationProperties(OutboxRelayProperties.class)
public class OutboxRelayConfig {

  /** The relay that sends the reply outbox to Kafka. */
  @Bean
  public OutboxRelay outboxRelay(
      ReplyOutboxJpaRepository replyOutboxRepository,
      KafkaOperations<String, String> kafkaTemplate,
      TransactionOperations transactionTemplate,
      OutboxRelayProperties properties) {
    return new OutboxRelay(
        replyOutboxRepository, kafkaTemplate, transactionTemplate, properties.sendTimeout());
  }

  /**
   * Runs the {@link OutboxRelay} every {@link OutboxRelayProperties#interval()} (pause between the
   * end of one run and the start of the next), if {@code booksmanager.outbox.relay.enabled}: on in
   * every environment (dev, stage, prod), off in the test profile (no Kafka; the tests call the
   * relay directly). The condition reads the property itself: conditions are evaluated before the
   * {@link OutboxRelayProperties} bean exists.
   */
  @Configuration
  @EnableScheduling
  @ConditionalOnBooleanProperty("booksmanager.outbox.relay.enabled")
  @RequiredArgsConstructor
  public static class Scheduling implements SchedulingConfigurer {

    private final OutboxRelay relay;
    private final OutboxRelayProperties properties;

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
      registrar.addFixedDelayTask(relay::relayPending, properties.interval());
    }
  }
}
