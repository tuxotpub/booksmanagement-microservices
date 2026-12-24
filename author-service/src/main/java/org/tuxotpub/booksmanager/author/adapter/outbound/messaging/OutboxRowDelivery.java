package org.tuxotpub.booksmanager.author.adapter.outbound.messaging;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.errors.InvalidTopicException;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.tuxotpub.booksmanager.common.logging.CorrelationId;

/**
 * Delivers a row of the saga reply outbox that {@link OutboxRowSender} has locked, in the sender's
 * transaction. A bean of its own: {@code @CorrelationId} needs the row as a parameter and only
 * works on calls through the Spring proxy, not within a class. Created by {@code
 * config/OutboxRelayConfig}.
 */
@Slf4j
@Transactional(propagation = Propagation.MANDATORY)
@RequiredArgsConstructor
public class OutboxRowDelivery {

  public static final String EVENT_TYPE_HEADER = "eventType";

  private final ReplyOutboxJpaRepository replyOutboxRepository;
  private final KafkaOperations<String, String> kafka;
  private final Duration sendTimeout;

  /** Sends {@code row} and deletes it; {@code false} if it must stay for a later run. */
  @CorrelationId("'outbox-' + #row.id")
  public boolean deliverOrDrop(ReplyOutboxEventEntity row) {
    try {
      send(row);
      log.debug("Delivered {} (key {})", row.getType(), row.getAggregateId());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    } catch (Exception e) {
      Throwable cause = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
      if (!isPermanent(cause)) {
        log.warn(
            "Sending {} (key {}) to {} failed, retrying later: {}",
            row.getType(),
            row.getAggregateId(),
            AuthorOutboxEventPublisher.REPLIES_TOPIC,
            cause.toString());
        return false;
      }
      log.error(
          "Dropping undeliverable {} (key {}, payload {})",
          row.getType(),
          row.getAggregateId(),
          row.getPayload(),
          cause);
    }
    replyOutboxRepository.deleteById(row.getId());
    return true;
  }

  private void send(ReplyOutboxEventEntity row) throws Exception {
    ProducerRecord<String, String> record =
        new ProducerRecord<>(
            AuthorOutboxEventPublisher.REPLIES_TOPIC, row.getAggregateId(), row.getPayload());
    record.headers().add(EVENT_TYPE_HEADER, row.getType().getBytes(StandardCharsets.UTF_8));
    kafka.send(record).get(sendTimeout.toMillis(), TimeUnit.MILLISECONDS);
  }

  /** Retrying cannot fix these. */
  private static boolean isPermanent(Throwable e) {
    return e instanceof RecordTooLargeException || e instanceof InvalidTopicException;
  }
}
