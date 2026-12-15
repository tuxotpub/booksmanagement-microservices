package org.tuxotpub.booksmanager.publication.adapter.outbound.messaging

import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.tuxotpub.booksmanager.publication.application.port.outbound.PublicationEventPublisherPort
import org.tuxotpub.booksmanager.publication.domain.PublicationAuthorsChanged
import tools.jackson.databind.json.JsonMapper
import java.time.LocalDate

/**
 * Outbound adapter: implements [PublicationEventPublisherPort] with the transactional outbox pattern.
 * The event row is inserted into `bm.outbox` and deleted again, both in the caller's transaction (hence
 * `MANDATORY`): Debezium reads the INSERT from the WAL and publishes it to Kafka topic [TOPIC] once the transaction
 * has committed (the Outbox Event Router ignores the DELETE), so the table stays empty and needs no cleanup.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class PublicationOutboxEventPublisher(
    private val outboxRepository: OutboxJpaRepository,
    private val jsonMapper: JsonMapper,
) : PublicationEventPublisherPort {

    companion object {
        const val AGGREGATE_TYPE = "publication"
        /** Topic the Debezium Outbox Event Router routes [AGGREGATE_TYPE] events to. */
        const val TOPIC = "$AGGREGATE_TYPE.events"
        const val AUTHORS_CHANGED = "PublicationAuthorsChanged"
    }

    /** Key = the publication's ISBN. */
    override fun publish(event: PublicationAuthorsChanged) =
        write(event.publicationIsbn, AUTHORS_CHANGED, event.toMessage())

    private fun write(aggregateId: String, type: String, message: Any) {
        val row = OutboxEventEntity(
            aggregateType = AGGREGATE_TYPE,
            aggregateId = aggregateId,
            type = type,
            payload = jsonMapper.writeValueAsString(message),
        )
        // flush: the INSERT must reach the database (and so the WAL); deleting a still unflushed new entity
        // would let Hibernate drop the insert altogether
        outboxRepository.saveAndFlush(row)
        outboxRepository.delete(row)
    }
}

/*
 * Wire formats (topic `publication.events`); keep them stable (add fields only), author-service reads them. They
 * carry public keys (publication ISBN, author ISNI) and the publication's details, never database ids.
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
    val keptIsnis: List<String>,
)

fun PublicationAuthorsChanged.toMessage() = PublicationAuthorsChangedMessage(
    isbn = publicationIsbn,
    title = title,
    description = description,
    releaseDate = releaseDate,
    type = type,
    addedIsnis = addedAuthorIsnis.sorted(),
    removedIsnis = removedAuthorIsnis.sorted(),
    keptIsnis = keptAuthorIsnis.sorted(),
)
