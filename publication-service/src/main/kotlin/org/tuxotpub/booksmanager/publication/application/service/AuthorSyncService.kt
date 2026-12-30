package org.tuxotpub.booksmanager.publication.application.service

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.tuxotpub.booksmanager.publication.application.port.inbound.AuthorSyncUseCase
import org.tuxotpub.booksmanager.publication.application.port.outbound.PublicationEventPublisherPort
import org.tuxotpub.booksmanager.publication.application.port.outbound.PublicationRepositoryPort
import org.tuxotpub.booksmanager.publication.domain.AuthorPublicationsConfirmed
import org.tuxotpub.booksmanager.publication.domain.AuthorPublicationsRejected
import org.tuxotpub.booksmanager.publication.domain.AuthorReference
import org.tuxotpub.booksmanager.publication.domain.Isbn
import org.tuxotpub.booksmanager.publication.domain.Isni
import org.tuxotpub.booksmanager.publication.domain.Publication

/**
 * Publication side of the reference saga: applies author-service's reference changes and its authors' details
 * (replying with a confirmation, with the publications' details, for the linked publications and a rejection for
 * unknown ones), confirms this service's pending references that author-service linked and marks those it
 * rejected. A publication that loses its last linked author (pending or confirmed, rejected ones don't count) is
 * deleted. Never publishes a `PublicationAuthorsChanged`, so nothing echoes back.
 */
@Service
@Transactional
class AuthorSyncService(
    private val publicationRepository: PublicationRepositoryPort,
    private val eventPublisher: PublicationEventPublisherPort
) : AuthorSyncUseCase {

    override fun onAuthorPublicationsChanged(
        author: AuthorReference,
        addedIsbns: Set<Isbn>,
        removedIsbns: Set<Isbn>,
        keptIsbns: Set<Isbn>
    ) {
        val isni = author.isni
        val confirmed = ArrayList<Publication>()
        val rejected = LinkedHashSet<Isbn>()
        (addedIsbns + removedIsbns + keptIsbns).forEach { isbn ->
            val added = isbn in addedIsbns
            val publication = publicationRepository.findByIsbn(isbn)
            if (publication == null) {
                if (added) rejected += isbn
                return@forEach
            }
            if (added) confirmed += publication
            val synced = when {
                added -> publication.addAuthor(author)
                isbn in removedIsbns -> publication.removeAuthor(isni)
                else -> publication.refreshAuthor(author)
            }
            when {
                synced.hasSameStateAs(publication) -> Unit

                publication.hasLinkedAuthors && !synced.hasLinkedAuthors -> {
                    // no publication without linked authors: it was the last one
                    publicationRepository.deleteByIsbn(isbn)
                    log.info("Deleted publication {}: its last author {} was removed", isbn, isni)
                }

                else -> publicationRepository.save(synced)
            }
        }
        if (confirmed.isNotEmpty()) {
            eventPublisher.publish(AuthorPublicationsConfirmed(isni, LinkedHashSet(confirmed)))
        }
        if (rejected.isNotEmpty()) {
            log.info(
                "Rejecting unknown publications {} referenced by author {}",
                rejected,
                isni
            )
            eventPublisher.publish(AuthorPublicationsRejected(isni, rejected))
        }
    }

    override fun onPublicationAuthorsConfirmed(isbn: Isbn, confirmed: Set<AuthorReference>) {
        val publication = publicationRepository.findByIsbn(isbn) ?: return
        val updated = publication.confirmAuthors(confirmed)
        if (!updated.hasSameStateAs(publication)) publicationRepository.save(updated)
    }

    override fun onPublicationAuthorsRejected(isbn: Isbn, rejectedIsnis: Set<Isni>) {
        val publication = publicationRepository.findByIsbn(isbn) ?: return
        val compensated = publication.rejectAuthors(rejectedIsnis)
        if (!compensated.hasSameStateAs(publication)) {
            log.info(
                "Compensating publication {}: marking pending references {} as rejected",
                isbn,
                rejectedIsnis
            )
            publicationRepository.save(compensated)
        }
    }

    private companion object {
        private val log = LoggerFactory.getLogger(AuthorSyncService::class.java)
    }
}
