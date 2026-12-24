package org.tuxotpub.booksmanager.author.adapter.outbound.messaging;

import lombok.RequiredArgsConstructor;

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
 * of this service. Each row is sent and deleted in one transaction that holds the lock on it
 * ({@link OutboxRowSender}), and it is always the oldest one: the instances take turns, so the
 * order is kept, and any of them carries on when another one stops.
 */
@RequiredArgsConstructor
public class OutboxRelay {

  /** Rows per run at most. */
  private static final int BATCH_SIZE = 100;

  private final OutboxRowSender rowSender;

  /** Delivers the pending rows (at most one batch); returns how many were delivered or dropped. */
  public int relayPending() {
    int done = 0;
    while (done < BATCH_SIZE && rowSender.sendOldest()) {
      done++;
    }
    return done;
  }
}
