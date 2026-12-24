package org.tuxotpub.booksmanager.publication.adapter.inbound.messaging

import java.nio.charset.StandardCharsets
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.slf4j.LoggerFactory
import org.tuxotpub.booksmanager.publication.domain.Isbn
import org.tuxotpub.booksmanager.publication.domain.Isni

/** What [AuthorEventListener] and [AuthorReplyListener] do alike with a record. */
object EventRecords {

    const val EVENT_TYPE_HEADER = "eventType"

    /** Correlation id of a listener call (`@CorrelationId`): the coordinates of its parameter `record`. */
    internal const val CORRELATION_ID =
        "#record.topic() + '-' + #record.partition() + '@' + #record.offset()"
    private val log = LoggerFactory.getLogger(EventRecords::class.java)

    /**
     * Passes the record's event type (null without the header) and value to the handler; empty records are ignored.
     */
    internal fun handle(
        record: ConsumerRecord<String, String>,
        handler: (eventType: String?, value: String) -> Unit
    ) {
        val value: String? = record.value()
        if (value == null) {
            log.debug("Ignoring empty record on {} (key {})", record.topic(), record.key())
            return
        }
        val eventType = record.headers().lastHeader(EVENT_TYPE_HEADER)
            ?.value()
            ?.toString(StandardCharsets.UTF_8)
        log.debug("Received {} (key {})", eventType, record.key())
        handler(eventType, value)
    }

    internal fun logIgnored(record: ConsumerRecord<String, String>, eventType: String?) =
        log.debug("Ignoring event type {} on {} (key {})", eventType, record.topic(), record.key())
}

/** The ISBNs of a message list, in order. */
internal fun List<String>.toIsbns(): Set<Isbn> = mapTo(LinkedHashSet(), ::Isbn)

/** The ISNIs of a message list, in order. */
internal fun List<String>.toIsnis(): Set<Isni> = mapTo(LinkedHashSet(), ::Isni)
