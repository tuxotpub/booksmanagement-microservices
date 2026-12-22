package org.tuxotpub.booksmanager.author.adapter.outbound.messaging;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Spring Data repository of the outbox rows streamed by Debezium ({@code bm.outbox}). */
public interface OutboxJpaRepository extends JpaRepository<OutboxEventEntity, UUID> {}
