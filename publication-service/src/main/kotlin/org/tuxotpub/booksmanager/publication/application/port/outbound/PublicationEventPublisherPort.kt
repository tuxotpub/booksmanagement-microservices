package org.tuxotpub.booksmanager.publication.application.port.outbound

import org.tuxotpub.booksmanager.publication.domain.AuthorPublicationsConfirmed
import org.tuxotpub.booksmanager.publication.domain.AuthorPublicationsRejected
import org.tuxotpub.booksmanager.publication.domain.PublicationAuthorsChanged

/**
 * Driven port: publishes publication events to other services.
 *
 * Must be called inside the transaction that changes the publication: the implementation (transactional outbox)
 * stores the event in that transaction, so it is published if and only if the change commits.
 */
interface PublicationEventPublisherPort {

    /** Saga step: this publication's author references changed. */
    fun publish(event: PublicationAuthorsChanged)

    /** Saga reply: author-service's added references to existing publications were linked. */
    fun publish(event: AuthorPublicationsConfirmed)

    /** Saga reply (compensation): author-service's added references to unknown publications were not linked. */
    fun publish(event: AuthorPublicationsRejected)
}
