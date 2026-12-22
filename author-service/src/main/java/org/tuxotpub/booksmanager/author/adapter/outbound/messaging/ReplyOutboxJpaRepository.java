package org.tuxotpub.booksmanager.author.adapter.outbound.messaging;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

/**
 * Spring Data repository of the saga reply outbox ({@code bm.reply_outbox}), delivered by {@link
 * OutboxRelay}.
 */
public interface ReplyOutboxJpaRepository extends JpaRepository<ReplyOutboxEventEntity, UUID> {

  /**
   * The oldest undelivered row, locked until the transaction ends: the relays of the other
   * instances wait for it (no {@code SKIP LOCKED}, which would let them overtake it).
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<ReplyOutboxEventEntity> findFirstByOrderBySeqAsc();
}
