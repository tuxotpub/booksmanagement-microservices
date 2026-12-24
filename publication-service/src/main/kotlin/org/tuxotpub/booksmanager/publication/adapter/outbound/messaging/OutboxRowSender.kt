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
import org.springframework.transaction.annotation.Transactional

/**
 * Sends one row of the saga reply outbox per call and deletes it, in one transaction that holds the lock on the row.
 * A bean of its own, separate from the loop in [OutboxRelay]: `@Transactional` only works on calls through the Spring
 * proxy, not within a class. Created by `config/OutboxRelayConfig`.
 */
@Transactional
class OutboxRowSender(
    private val replyOutboxRepository: ReplyOutboxJpaRepository,
    private val kafka: KafkaOperations<String, String>,
    private val sendTimeout: Duration
) {

    companion object {
        /** MDC key of the correlation id, the same as for HTTP requests (CorrelationIdFilter). */
        const val MDC_KEY = "correlationId"
        const val EVENT_TYPE_HEADER = "eventType"
        private val log = LoggerFactory.getLogger(OutboxRowSender::class.java)
    }

    /** Sends the oldest pending row and deletes it; `false` if there is none or it must stay for a later run. */
    fun sendOldest(): Boolean {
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
