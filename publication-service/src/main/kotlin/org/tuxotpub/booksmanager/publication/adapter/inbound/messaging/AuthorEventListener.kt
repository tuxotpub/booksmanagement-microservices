package org.tuxotpub.booksmanager.publication.adapter.inbound.messaging

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component
import org.tuxotpub.booksmanager.publication.application.port.inbound.AuthorSyncUseCase
import org.tuxotpub.booksmanager.publication.domain.Author
import tools.jackson.databind.json.JsonMapper

/**
 * Inbound messaging adapter: consumes author-service's own changes (`AuthorPublicationsChanged`, key = ISNI), published
 * by Debezium from its outbox, and hands them to the [AuthorSyncUseCase]. Its saga replies have their own consumer:
 * [AuthorReplyListener].
 *
 * Delivery is at-least-once; the use case is idempotent.
 */
@Component
class AuthorEventListener(
    private val authorSync: AuthorSyncUseCase,
    private val jsonMapper: JsonMapper
) {

    companion object {
        const val EVENTS_TOPIC = "author.events"
        const val AUTHOR_PUBLICATIONS_CHANGED = "AuthorPublicationsChanged"
    }

    /** Its own consumer group (prefix: `spring.kafka.consumer.group-id`), so the two listeners don't rebalance each other. */
    @KafkaListener(topics = [EVENTS_TOPIC], groupId = "\${spring.kafka.consumer.group-id}-events")
    fun onMessage(record: ConsumerRecord<String, String>) =
        EventRecords.handle(record) { eventType, value ->
            when (eventType) {
                AUTHOR_PUBLICATIONS_CHANGED -> {
                    val message = jsonMapper.readValue(
                        value,
                        AuthorPublicationsChangedMessage::class.java
                    )
                    authorSync.onAuthorPublicationsChanged(
                        message.author(),
                        message.addedIsbns.orEmpty().toSet(),
                        message.removedIsbns.orEmpty().toSet(),
                        message.keptIsbns.orEmpty().toSet()
                    )
                }

                else -> EventRecords.logIgnored(record, eventType)
            }
        }
}

/**
 * Wire format of author-service's `AuthorPublicationsChanged`: the author's ISNI and current details, and the changed
 * publication references. Unknown fields are ignored; missing lists mean no change, missing details (messages of an
 * older version) leave the author's copy as it is.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class AuthorPublicationsChangedMessage(
    val isni: String,
    val name: String? = null,
    val surname: String? = null,
    val email: String? = null,
    val addedIsbns: List<String>? = null,
    val removedIsbns: List<String>? = null,
    val keptIsbns: List<String>? = null
) {
    fun author() = Author(isni, name, surname, email)
}
