package org.tuxotpub.booksmanager.author.adapter.outbound.messaging;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/** Spring Data repository of the outbox rows. */
public interface OutboxJpaRepository extends JpaRepository<OutboxEventEntity, UUID> {

    /** The oldest undelivered rows, oldest first. */
    List<OutboxEventEntity> findTop100ByOrderBySeqAsc();
}
