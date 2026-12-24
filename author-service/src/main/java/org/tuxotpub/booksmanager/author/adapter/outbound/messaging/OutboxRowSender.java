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
import org.slf4j.MDC;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sends one row of the saga reply outbox per call and deletes it, in one transaction that holds the
 * lock on the row. A bean of its own, separate from the loop in {@link OutboxRelay}: {@code
 * @Transactional} only works on calls through the Spring proxy, not within a class. Created by
 * {@code config/OutboxRelayConfig}.
 */
@Slf4j
@Transactional
@RequiredArgsConstructor
public class OutboxRowSender {

  /** MDC key of the correlation id, the same as for HTTP requests (CorrelationIdFilter). */
  public static final String MDC_KEY = "correlationId";

  public static final String EVENT_TYPE_HEADER = "eventType";

  private final ReplyOutboxJpaRepository replyOutboxRepository;
  private final KafkaOperations<String, String> kafka;
  private final Duration sendTimeout;

  /**
   * Sends the oldest pending row and deletes it; {@code false} if there is none or it must stay for
   * a later run.
   */
  public boolean sendOldest() {
    ReplyOutboxEventEntity row = replyOutboxRepository.findFirstByOrderBySeqAsc().orElse(null);
    if (row == null) {
      return false;
    }
    try (MDC.MDCCloseable ignored = MDC.putCloseable(MDC_KEY, "outbox-" + row.getId())) {
      return deliverOrDrop(row);
    }
  }

  /** {@code false} if {@code row} must stay for a later run. */
  private boolean deliverOrDrop(ReplyOutboxEventEntity row) {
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
