package org.tuxotpub.booksmanager.publication.adapter.inbound.messaging

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component
import org.tuxotpub.booksmanager.common.logging.CorrelationId
import org.tuxotpub.booksmanager.publication.application.port.inbound.AuthorSyncUseCase
import org.tuxotpub.booksmanager.publication.domain.AuthorReference
import org.tuxotpub.booksmanager.publication.domain.Isbn
import org.tuxotpub.booksmanager.publication.domain.Isni
import org.tuxotpub.booksmanager.publication.domain.ReferenceStatus
import tools.jackson.databind.json.JsonMapper

/**
 * Inbound messaging adapter: consumes author-service's saga replies to this service's changes
 * (`PublicationAuthorsConfirmed`/`PublicationAuthorsRejected`, key = the publication's ISBN), sent by its outbox relay,
 * and hands them to the [AuthorSyncUseCase]. Its own changes have their own consumer: [AuthorEventListener].
 *
 * Delivery is at-least-once; the use case is idempotent.
 */
@Component
class AuthorReplyListener(
    private val authorSync: AuthorSyncUseCase,
    private val jsonMapper: JsonMapper
) {

    companion object {
        const val REPLIES_TOPIC = "author.replies"
        const val PUBLICATION_AUTHORS_CONFIRMED = "PublicationAuthorsConfirmed"
        const val PUBLICATION_AUTHORS_REJECTED = "PublicationAuthorsRejected"
    }

    /** Its own consumer group (prefix: `spring.kafka.consumer.group-id`), so the two listeners don't rebalance each other. */
    @KafkaListener(topics = [REPLIES_TOPIC], groupId = "\${spring.kafka.consumer.group-id}-replies")
    @CorrelationId(EventRecords.CORRELATION_ID)
    fun onMessage(record: ConsumerRecord<String, String>) =
        EventRecords.handle(record) { eventType, value ->
            when (eventType) {
                PUBLICATION_AUTHORS_CONFIRMED -> {
                    val message = jsonMapper.readValue(
                        value,
                        PublicationAuthorsConfirmedMessage::class.java
                    )
                    authorSync.onPublicationAuthorsConfirmed(
                        Isbn(message.isbn),
                        message.confirmedAuthors()
                    )
                }

                PUBLICATION_AUTHORS_REJECTED -> {
                    val message = jsonMapper.readValue(
                        value,
                        PublicationAuthorsRejectedMessage::class.java
                    )
                    authorSync.onPublicationAuthorsRejected(
                        Isbn(message.isbn),
                        message.rejectedIsnis.orEmpty().toIsnis()
                    )
                }

                else -> EventRecords.logIgnored(record, eventType)
            }
        }
}

/*
 * Wire formats of author-service's saga replies (topic `author.replies`). Unknown fields are ignored; missing details
 * (messages of an older version) leave the authors' copy as it is.
 */

/** An author's details in an author-service message. */
@JsonIgnoreProperties(ignoreUnknown = true)
data class AuthorDetailsMessage(
    val isni: String,
    val name: String? = null,
    val surname: String? = null,
    val email: String? = null
) {
    /** As a (confirmed) reference: author-service knows the author. */
    fun author() = AuthorReference(
        isni = Isni(isni),
        name = name,
        surname = surname,
        email = email,
        status = ReferenceStatus.CONFIRMED
    )
}

/**
 * Wire format of author-service's `PublicationAuthorsConfirmed` saga reply: of the authors publication [isbn] added,
 * [confirmedIsnis] exist and are linked; [authors] holds the same authors with their details.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class PublicationAuthorsConfirmedMessage(
    val isbn: String,
    val confirmedIsnis: List<String>? = null,
    val authors: List<AuthorDetailsMessage>? = null
) {
    /** The confirmed authors with their details; an ISNI without details stands for itself alone. */
    fun confirmedAuthors(): Set<AuthorReference> {
        val confirmed = authors.orEmpty().mapTo(LinkedHashSet()) { it.author() }
        // a set holds an ISNI only once: this adds just those without details
        confirmedIsnis.orEmpty().toIsnis().mapTo(confirmed) {
            AuthorReference(isni = it, status = ReferenceStatus.CONFIRMED)
        }
        return confirmed
    }
}

/**
 * Wire format of author-service's `PublicationAuthorsRejected` saga reply: the authors [rejectedIsnis] that publication
 * [isbn] added don't exist there.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class PublicationAuthorsRejectedMessage(
    val isbn: String,
    val rejectedIsnis: List<String>? = null
)
