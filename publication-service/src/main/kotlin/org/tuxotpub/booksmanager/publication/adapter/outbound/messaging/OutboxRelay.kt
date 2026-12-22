package org.tuxotpub.booksmanager.publication.adapter.outbound.messaging

import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.errors.InvalidTopicException
import org.apache.kafka.common.errors.RecordTooLargeException
import org.slf4j.LoggerFactory
import org.slf4j.MDC
import org.springframework.kafka.core.KafkaOperations
import org.springframework.transaction.support.TransactionOperations

/**
 * Delivers the saga reply outbox (`bm.reply_outbox`, written by [PublicationOutboxEventPublisher]) to Kafka topic
 * [PublicationOutboxEventPublisher.REPLIES_TOPIC] with a Kafka producer (no Debezium): oldest row first, key =
 * `aggregateid` (the author's ISNI), header `eventType` = `type`, value = `payload` as-is (the same record layout as
 * Debezium's Outbox Event Router). Each row is deleted once Kafka has acknowledged it.
 *
 * Delivery is at-least-once and in order: every send waits for the acknowledgement ([sendTimeout]); the run stops at
 * the first row that can't be delivered (broker down, timeout, ...) and the next run starts again with it. A timed-out
 * send may still arrive later, so a reply can arrive twice: author-service's handling is idempotent. A row that can
 * never be delivered (too large, invalid topic) is logged at ERROR with its payload and dropped, so it doesn't block
 * the rows behind it.
 * Triggered by `config/OutboxRelayConfig` (scheduled) in every instance of this service. Each row is sent and deleted
 * in one transaction that holds the lock on it, and it is always the oldest one: the instances take turns, so the order
 * is kept, and any of them carries on when another one stops. Created by `config/OutboxRelayConfig`.
 */
class OutboxRelay(
    private val replyOutboxRepository: ReplyOutboxJpaRepository,
    private val kafka: KafkaOperations<String, String>,
    private val transaction: TransactionOperations,
    private val sendTimeout: Duration
) {

    companion object {
        /** MDC key of the correlation id, the same as for HTTP requests (CorrelationIdFilter). */
        const val MDC_KEY = "correlationId"
        const val EVENT_TYPE_HEADER = "eventType"

        /** Rows per run at most. */
        private const val BATCH_SIZE = 100
        private val log = LoggerFactory.getLogger(OutboxRelay::class.java)
    }

    /** Delivers the pending rows (at most one batch); returns how many were delivered or dropped. */
    fun relayPending(): Int {
        var done = 0
        while (done < BATCH_SIZE && transaction.execute { relayOldest() } == true) done++
        return done
    }

    /** `false` if there is no pending row or it must stay for a later run. */
    private fun relayOldest(): Boolean {
        val row = replyOutboxRepository.findFirstByOrderBySeqAsc() ?: return false
        return MDC.putCloseable(MDC_KEY, "outbox-${row.id}").use { deliverOrDrop(row) }
    }

    /** `false` if [row] must stay for a later run. */
    private fun deliverOrDrop(row: ReplyOutboxEventEntity): Boolean {
        try {
            send(row)
            log.debug("Delivered {} (key {})", row.type, row.aggregateId)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            return false
        } catch (e: Exception) {
            val cause = (e as? ExecutionException)?.cause ?: e
            if (!isPermanent(cause)) {
                log.warn(
                    "Sending {} (key {}) to {} failed, retrying later: {}",
                    row.type,
                    row.aggregateId,
                    PublicationOutboxEventPublisher.REPLIES_TOPIC,
                    cause.toString()
                )
                return false
            }
            log.error(
                "Dropping undeliverable {} (key {}, payload {})",
                row.type,
                row.aggregateId,
                row.payload,
                cause
            )
        }
        replyOutboxRepository.deleteById(row.id)
        return true
    }

    private fun send(row: ReplyOutboxEventEntity) {
        val record = ProducerRecord<String, String>(
            PublicationOutboxEventPublisher.REPLIES_TOPIC,
            row.aggregateId,
            row.payload
        )
        record.headers().add(
            EVENT_TYPE_HEADER,
            row.type.orEmpty().toByteArray(StandardCharsets.UTF_8)
        )
        kafka.send(record).get(sendTimeout.toMillis(), TimeUnit.MILLISECONDS)
    }

    /** Retrying cannot fix these. */
    private fun isPermanent(e: Throwable) =
        e is RecordTooLargeException || e is InvalidTopicException
}
