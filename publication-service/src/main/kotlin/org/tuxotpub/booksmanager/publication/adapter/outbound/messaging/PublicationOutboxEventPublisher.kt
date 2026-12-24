package org.tuxotpub.booksmanager.publication.adapter.outbound.messaging

import java.time.LocalDate
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.tuxotpub.booksmanager.publication.application.port.outbound.PublicationEventPublisherPort
import org.tuxotpub.booksmanager.publication.domain.AuthorPublicationsConfirmed
import org.tuxotpub.booksmanager.publication.domain.AuthorPublicationsRejected
import org.tuxotpub.booksmanager.publication.domain.Publication
import org.tuxotpub.booksmanager.publication.domain.PublicationAuthorsChanged
import tools.jackson.databind.json.JsonMapper

/**
 * Outbound adapter: implements [PublicationEventPublisherPort] with the transactional outbox pattern, in the caller's
 * transaction (hence `MANDATORY`), so an event exists if and only if the change commits. Two outboxes:
 *
 * - this service's changes go to `bm.outbox` and are deleted again right away: Debezium reads the INSERT from the WAL
 *   and publishes it to Kafka topic [EVENTS_TOPIC] once the transaction has committed (the Outbox Event Router ignores
 *   the DELETE), so the table stays empty;
 * - its saga replies go to `bm.reply_outbox`, which [OutboxRelay] sends with a Kafka producer to topic
 *   [REPLIES_TOPIC] (no Debezium) and empties.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class PublicationOutboxEventPublisher(
    private val outboxRepository: OutboxJpaRepository,
    private val replyOutboxRepository: ReplyOutboxJpaRepository,
    private val jsonMapper: JsonMapper
) : PublicationEventPublisherPort {

    companion object {
        const val AGGREGATE_TYPE = "publication"

        /** Topic the Debezium Outbox Event Router routes [AGGREGATE_TYPE] events to. */
        const val EVENTS_TOPIC = "$AGGREGATE_TYPE.events"

        /** Topic [OutboxRelay] sends the saga replies to. */
        const val REPLIES_TOPIC = "$AGGREGATE_TYPE.replies"
        const val AUTHORS_CHANGED = "PublicationAuthorsChanged"
        const val AUTHOR_PUBLICATIONS_CONFIRMED = "AuthorPublicationsConfirmed"
        const val AUTHOR_PUBLICATIONS_REJECTED = "AuthorPublicationsRejected"
    }

    /** Key = the publication's ISBN. */
    override fun publish(event: PublicationAuthorsChanged) {
        val row = OutboxEventEntity(
            aggregateType = AGGREGATE_TYPE,
            aggregateId = event.publicationIsbn.value,
            type = AUTHORS_CHANGED,
            payload = jsonMapper.writeValueAsString(event.toMessage())
        )
        // flush: the INSERT must reach the database (and so the WAL); deleting a still unflushed new entity
        // would let Hibernate drop the insert altogether
        outboxRepository.saveAndFlush(row)
        outboxRepository.delete(row)
    }

    /** Key = the ISNI of the author to confirm, so replies for one author stay ordered (same partition). */
    override fun publish(event: AuthorPublicationsConfirmed) =
        reply(event.authorIsni.value, AUTHOR_PUBLICATIONS_CONFIRMED, event.toMessage())

    /** Key = the ISNI of the author to compensate, so replies for one author stay ordered (same partition). */
    override fun publish(event: AuthorPublicationsRejected) =
        reply(event.authorIsni.value, AUTHOR_PUBLICATIONS_REJECTED, event.toMessage())

    private fun reply(key: String, type: String, message: Any) {
        replyOutboxRepository.saveAndFlush(
            ReplyOutboxEventEntity(
                aggregateType = AGGREGATE_TYPE,
                aggregateId = key,
                type = type,
                payload = jsonMapper.writeValueAsString(message)
            )
        )
    }
}

/*
 * Wire formats (topics `publication.events` and `publication.replies`: the outbox payloads, published as-is); keep
 * them stable (add fields only): author-service reads them, and reply rows may wait in `bm.reply_outbox` across a
 * deployment. They carry public keys (publication ISBN, author ISNI) and the publication's details, never database ids.
 */

/** Wire format of [PublicationAuthorsChanged]; `releaseDate` is an ISO-8601 date (`yyyy-MM-dd`). */
data class PublicationAuthorsChangedMessage(
    val isbn: String,
    val title: String?,
    val description: String?,
    val releaseDate: LocalDate?,
    val type: String?,
    val addedIsnis: List<String>,
    val removedIsnis: List<String>,
    val keptIsnis: List<String>
)

fun PublicationAuthorsChanged.toMessage() = PublicationAuthorsChangedMessage(
    isbn = publicationIsbn.value,
    title = title,
    description = description,
    releaseDate = releaseDate,
    type = type,
    addedIsnis = addedAuthorIsnis.map { it.value }.sorted(),
    removedIsnis = removedAuthorIsnis.map { it.value }.sorted(),
    keptIsnis = keptAuthorIsnis.map { it.value }.sorted()
)

/** A publication's details in a saga reply; `releaseDate` is an ISO-8601 date (`yyyy-MM-dd`). */
data class PublicationDetailsMessage(
    val isbn: String,
    val title: String?,
    val description: String?,
    val releaseDate: LocalDate?,
    val type: String?
)

/** Wire format of [AuthorPublicationsConfirmed]: `confirmedIsbns` and the same publications with their details. */
data class AuthorPublicationsConfirmedMessage(
    val isni: String,
    val confirmedIsbns: List<String>,
    val publications: List<PublicationDetailsMessage>
)

/** Wire format of [AuthorPublicationsRejected]. */
data class AuthorPublicationsRejectedMessage(val isni: String, val rejectedIsbns: List<String>)

fun AuthorPublicationsConfirmed.toMessage() = AuthorPublicationsConfirmedMessage(
    isni = authorIsni.value,
    confirmedIsbns = publicationIsbns.map { it.value }.sorted(),
    publications = publications.map { it.toDetailsMessage() }.sortedBy { it.isbn }
)

fun AuthorPublicationsRejected.toMessage() = AuthorPublicationsRejectedMessage(
    isni = authorIsni.value,
    rejectedIsbns = publicationIsbns.map { it.value }.sorted()
)

private fun Publication.toDetailsMessage() =
    PublicationDetailsMessage(isbn.value, title, description, releaseDate, type)
