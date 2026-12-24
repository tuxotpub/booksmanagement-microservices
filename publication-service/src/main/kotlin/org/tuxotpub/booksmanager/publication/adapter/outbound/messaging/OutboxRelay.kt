package org.tuxotpub.booksmanager.publication.adapter.outbound.messaging

/**
 * Delivers the saga reply outbox (`bm.reply_outbox`, written by [PublicationOutboxEventPublisher]) to Kafka topic
 * [PublicationOutboxEventPublisher.REPLIES_TOPIC] with a Kafka producer (no Debezium): oldest row first, key =
 * `aggregateid` (the author's ISNI), header `eventType` = `type`, value = `payload` as-is (the same record layout as
 * Debezium's Outbox Event Router). Each row is deleted once Kafka has acknowledged it.
 *
 * Delivery is at-least-once and in order: every send waits for the acknowledgement (`sendTimeout`); the run stops at
 * the first row that can't be delivered (broker down, timeout, ...) and the next run starts again with it. A timed-out
 * send may still arrive later, so a reply can arrive twice: author-service's handling is idempotent. A row that can
 * never be delivered (too large, invalid topic) is logged at ERROR with its payload and dropped, so it doesn't block
 * the rows behind it.
 * Triggered by `config/OutboxRelayConfig` (scheduled) in every instance of this service. Each row is sent and deleted
 * in one transaction that holds the lock on it ([OutboxRowSender]), and it is always the oldest one: the instances take
 * turns, so the order is kept, and any of them carries on when another one stops. Created by `config/OutboxRelayConfig`.
 */
class OutboxRelay(private val rowSender: OutboxRowSender) {

    private companion object {
        /** Rows per run at most. */
        const val BATCH_SIZE = 100
    }

    /** Delivers the pending rows (at most one batch); returns how many were delivered or dropped. */
    fun relayPending(): Int {
        var done = 0
        while (done < BATCH_SIZE && rowSender.sendOldest()) done++
        return done
    }
}
