package org.tuxotpub.booksmanager.publication.adapter.outbound.messaging

import org.springframework.transaction.annotation.Transactional

/**
 * Sends one row of the saga reply outbox per call and deletes it ([OutboxRowDelivery]), in one transaction that holds
 * the lock on the row. A bean of its own, separate from the loop in [OutboxRelay]: `@Transactional` only works on calls
 * through the Spring proxy, not within a class. Created by `config/OutboxRelayConfig`.
 */
@Transactional
class OutboxRowSender(
    private val replyOutboxRepository: ReplyOutboxJpaRepository,
    private val rowDelivery: OutboxRowDelivery
) {

    /** Sends the oldest pending row and deletes it; `false` if there is none or it must stay for a later run. */
    fun sendOldest(): Boolean {
        val row = replyOutboxRepository.findFirstByOrderBySeqAsc() ?: return false
        return rowDelivery.deliverOrDrop(row)
    }
}
