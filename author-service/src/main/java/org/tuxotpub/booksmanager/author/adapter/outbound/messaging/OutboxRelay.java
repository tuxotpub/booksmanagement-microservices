package org.tuxotpub.booksmanager.author.adapter.outbound.messaging;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.errors.InvalidTopicException;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.slf4j.MDC;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Delivers the saga reply outbox ({@code bm.reply_outbox}, written by {@link
 * AuthorOutboxEventPublisher}) to Kafka topic {@link AuthorOutboxEventPublisher#REPLIES_TOPIC} with
 * a Kafka producer (no Debezium): oldest row first, key = {@code aggregateid} (the publication's
 * ISBN), header {@code eventType} = {@code type}, value = {@code payload} as-is (the same record
 * layout as Debezium's Outbox Event Router). Each row is deleted once Kafka has acknowledged it.
 *
 * <p>Delivery is at-least-once and in order: every send waits for the acknowledgement ({@code
 * sendTimeout}); the run stops at the first row that can't be delivered (broker down, timeout, ...)
 * and the next run starts again with it. A timed-out send may still arrive later, so a reply can
 * arrive twice: publication-service's handling is idempotent. A row that can never be delivered
 * (too large, invalid topic) is logged at ERROR with its payload and dropped, so it doesn't block
 * the rows behind it. Triggered by {@code config/OutboxRelayConfig} (scheduled) in every instance
 * of this service. Each row is sent and deleted in one transaction that holds the lock on it, and
 * it is always the oldest one: the instances take turns, so the order is kept, and any of them
 * carries on when another one stops.
 */
@Slf4j
public class OutboxRelay {

  /** MDC key of the correlation id, the same as for HTTP requests (CorrelationIdFilter). */
  public static final String MDC_KEY = "correlationId";

  public static final String EVENT_TYPE_HEADER = "eventType";

  /** Rows per run at most. */
  private static final int BATCH_SIZE = 100;

  private final ReplyOutboxJpaRepository replyOutboxRepository;
  private final KafkaOperations<String, String> kafka;
  private final TransactionOperations transaction;
  private final Duration sendTimeout;

  /** Created by {@code config/OutboxRelayConfig}. */
  public OutboxRelay(
      ReplyOutboxJpaRepository replyOutboxRepository,
      KafkaOperations<String, String> kafka,
      TransactionOperations transaction,
      Duration sendTimeout) {
    this.replyOutboxRepository = replyOutboxRepository;
    this.kafka = kafka;
    this.transaction = transaction;
    this.sendTimeout = sendTimeout;
  }

  /** Delivers the pending rows (at most one batch); returns how many were delivered or dropped. */
  public int relayPending() {
    int done = 0;
    while (done < BATCH_SIZE && Boolean.TRUE.equals(transaction.execute(status -> relayOldest()))) {
      done++;
    }
    return done;
  }

  /** {@code false} if there is no pending row or it must stay for a later run. */
  private boolean relayOldest() {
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
