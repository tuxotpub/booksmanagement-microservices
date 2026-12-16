package org.tuxotpub.booksmanager.publication.application.service

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.tuxotpub.booksmanager.publication.application.port.inbound.AuthorSyncUseCase
import org.tuxotpub.booksmanager.publication.application.port.outbound.PublicationRepositoryPort
import org.tuxotpub.booksmanager.publication.domain.Author
import org.tuxotpub.booksmanager.publication.domain.AuthorPublicationsReply
import org.tuxotpub.booksmanager.publication.domain.Publication

/**
 * Publication side of the reference saga: applies author-service's reference changes and its authors' details
 * (answering which publications were linked, with their details, and which are unknown), confirms this service's pending references that author-service linked and
 * compensates those it rejected. A publication that loses its last author (pending or confirmed) is deleted: no
 * publication remains without authors. Publishes nothing: the replies are the answers of author-service's calls, and a
 * `PublicationAuthorsChanged` would echo the change back.
 */
@Service
@Transactional
class AuthorSyncService(private val publicationRepository: PublicationRepositoryPort) :
    AuthorSyncUseCase {

    override fun onAuthorPublicationsChanged(
        author: Author,
        addedIsbns: Set<String>,
        removedIsbns: Set<String>,
        keptIsbns: Set<String>
    ): AuthorPublicationsReply {
        val isni = author.isni
        val confirmed = ArrayList<Publication>()
        val rejected = LinkedHashSet<String>()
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
                synced == publication -> Unit

                synced.authors.isEmpty() -> {
                    // no publication without authors: it was the last one
                    publicationRepository.deleteByIsbn(isbn)
                    log.info("Deleted publication {}: its last author {} was removed", isbn, isni)
                }

                else -> publicationRepository.save(synced)
            }
        }
        if (rejected.isNotEmpty()) {
            log.info(
                "Rejecting unknown publications {} referenced by author {}",
                rejected,
                isni
            )
        }
        return AuthorPublicationsReply(isni, confirmed, rejected)
    }

    override fun onPublicationAuthorsConfirmed(isbn: String, confirmed: Set<Author>) {
        val publication = publicationRepository.findByIsbn(isbn) ?: return
        val updated = publication.confirmAuthors(confirmed)
        if (updated != publication) publicationRepository.save(updated)
    }

    override fun onPublicationAuthorsRejected(isbn: String, rejectedIsnis: Set<String>) {
        val publication = publicationRepository.findByIsbn(isbn) ?: return
        val compensated = publication.rejectAuthors(rejectedIsnis)
        if (compensated != publication) {
            log.info(
                "Compensating publication {}: removing rejected pending references {}",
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
