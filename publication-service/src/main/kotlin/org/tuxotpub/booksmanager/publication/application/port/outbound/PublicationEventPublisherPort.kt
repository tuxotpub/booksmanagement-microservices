package org.tuxotpub.booksmanager.publication.application.port.outbound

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
}
