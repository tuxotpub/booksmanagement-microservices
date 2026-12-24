package org.tuxotpub.booksmanager.author.config;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.OutboxRelay;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.OutboxRowDelivery;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.OutboxRowSender;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.ReplyOutboxJpaRepository;

/**
 * The {@link OutboxRelay} of the saga reply outbox (Kafka producer = Boot's {@code KafkaTemplate},
 * waiting up to {@link OutboxRelayProperties#sendTimeout()} per record), and its schedule ({@link
 * Scheduling}).
 */
@Configuration
@EnableConfigurationProperties(OutboxRelayProperties.class)
public class OutboxRelayConfig {

  /** Delivers a locked row to Kafka. */
  @Bean
  public OutboxRowDelivery outboxRowDelivery(
      ReplyOutboxJpaRepository replyOutboxRepository,
      KafkaOperations<String, String> kafkaTemplate,
      OutboxRelayProperties properties) {
    return new OutboxRowDelivery(replyOutboxRepository, kafkaTemplate, properties.sendTimeout());
  }

  /** Sends one row per transaction. */
  @Bean
  public OutboxRowSender outboxRowSender(
      ReplyOutboxJpaRepository replyOutboxRepository, OutboxRowDelivery outboxRowDelivery) {
    return new OutboxRowSender(replyOutboxRepository, outboxRowDelivery);
  }

  /** The relay that sends the reply outbox to Kafka. */
  @Bean
  public OutboxRelay outboxRelay(OutboxRowSender outboxRowSender) {
    return new OutboxRelay(outboxRowSender);
  }

  /**
   * Runs the {@link OutboxRelay} every {@link OutboxRelayProperties#interval()} (pause between the
   * end of one run and the start of the next), if {@code booksmanager.outbox.relay.enabled}: on in
   * every environment (dev, stage, prod), off in the test profile (no Kafka; the tests call the
   * relay directly). The condition and {@code @Scheduled} read their property from the
   * environment, not from the {@link OutboxRelayProperties} bean.
   */
  @Configuration
  @EnableScheduling
  @ConditionalOnBooleanProperty("booksmanager.outbox.relay.enabled")
  @RequiredArgsConstructor
  public static class Scheduling {

    private final OutboxRelay relay;

    /** One run of the relay. */
    @Scheduled(fixedDelayString = "${booksmanager.outbox.relay.interval}")
    public void relayPending() {
      relay.relayPending();
    }
  }
}
