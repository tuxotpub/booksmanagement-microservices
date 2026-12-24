package org.tuxotpub.booksmanager.author.adapter.outbound.messaging;

import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sends one row of the saga reply outbox per call and deletes it ({@link OutboxRowDelivery}), in
 * one transaction that holds the lock on the row. A bean of its own, separate from the loop in
 * {@link OutboxRelay}: {@code @Transactional} only works on calls through the Spring proxy, not
 * within a class. Created by {@code config/OutboxRelayConfig}.
 */
@Transactional
@RequiredArgsConstructor
public class OutboxRowSender {

  private final ReplyOutboxJpaRepository replyOutboxRepository;
  private final OutboxRowDelivery rowDelivery;

  /**
   * Sends the oldest pending row and deletes it; {@code false} if there is none or it must stay for
   * a later run.
   */
  public boolean sendOldest() {
    return replyOutboxRepository
        .findFirstByOrderBySeqAsc()
        .map(rowDelivery::deliverOrDrop)
        .orElse(false);
  }
}
