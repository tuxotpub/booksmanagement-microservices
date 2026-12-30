package org.tuxotpub.booksmanager.publication.application.service

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.tuxotpub.booksmanager.common.paging.PageQuery
import org.tuxotpub.booksmanager.common.paging.PageResult
import org.tuxotpub.booksmanager.publication.application.port.inbound.PublicationCommandUseCase
import org.tuxotpub.booksmanager.publication.application.port.inbound.PublicationQueryUseCase
import org.tuxotpub.booksmanager.publication.application.port.outbound.PublicationEventPublisherPort
import org.tuxotpub.booksmanager.publication.application.port.outbound.PublicationRepositoryPort
import org.tuxotpub.booksmanager.publication.domain.Isbn
import org.tuxotpub.booksmanager.publication.domain.Isni
import org.tuxotpub.booksmanager.publication.domain.Publication
import org.tuxotpub.booksmanager.publication.domain.PublicationAlreadyExistsException
import org.tuxotpub.booksmanager.publication.domain.PublicationAuthorsChanged
import org.tuxotpub.booksmanager.publication.domain.PublicationNotFoundException

/**
 * Implements the publication use cases on top of the [PublicationRepositoryPort]; owns the transaction boundary.
 * Publications are identified by their ISBN (required, immutable); the database id stays internal. Author
 * references are ISNIs with a copy of the authors' details.
 * Every change of a publication's author references, and every change of its details while it has references, is
 * published (in the same transaction) as a [PublicationAuthorsChanged] event, so author-service can update its side
 * (its references and its copy of the publication's details). Added references are pending
 * until author-service confirms them (saga, see [AuthorSyncService]).
 * Who may call which operation is checked earlier, by the web security (config/SecurityConfig: librarians).
 */
@Service
@Transactional(readOnly = true)
class PublicationService(
    private val publicationRepository: PublicationRepositoryPort,
    private val eventPublisher: PublicationEventPublisherPort
) : PublicationCommandUseCase,
    PublicationQueryUseCase {

    @Transactional
    override fun save(publication: Publication): Publication {
        val isbn = publication.isbn
        publicationRepository.findByIsbn(isbn)
            ?.let { throw PublicationAlreadyExistsException.byIsbn(isbn) }
        val saved = publicationRepository.save(publication)
        publishChanges(before = null, after = saved)
        log.info("Created publication {}", isbn)
        return saved
    }

    @Transactional
    override fun update(publication: Publication): Publication {
        val isbn = publication.isbn
        val existing =
            publicationRepository.findByIsbn(isbn)
                ?: throw PublicationNotFoundException.byIsbn(isbn)
        val saved = publicationRepository.save(publication.requestedOver(existing))
        publishChanges(before = existing, after = saved)
        log.info("Updated publication {}", isbn)
        return saved
    }

    /**
     * Not read-only, so it reads from the primary database: the answer is cached, and a read replica
     * that lags behind would put an outdated state into the cache.
     */
    @Transactional
    override fun findByIsbn(isbn: Isbn): Publication =
        publicationRepository.findByIsbn(isbn) ?: throw PublicationNotFoundException.byIsbn(isbn)

    override fun findAll(query: PageQuery): PageResult<Publication> =
        publicationRepository.findAll(query)

    override fun findByAuthorIsni(isni: Isni, query: PageQuery): PageResult<Publication> =
        publicationRepository.findByAuthorIsni(isni, query)

    @Transactional
    override fun deleteByIsbn(isbn: Isbn) {
        val existing =
            publicationRepository.findByIsbn(isbn)
                ?: throw PublicationNotFoundException.byIsbn(isbn)
        publicationRepository.deleteByIsbn(existing.isbn)
        publishChanges(before = existing, after = null)
        log.info("Deleted publication {}", existing.isbn)
    }

    /** Publishes the change of the references, and of the details where there are references to update. */
    private fun publishChanges(before: Publication?, after: Publication?) {
        val event = PublicationAuthorsChanged.of(before, after)
        if (!event.isEmpty()) eventPublisher.publish(event)
    }

    private companion object {
        private val log = LoggerFactory.getLogger(PublicationService::class.java)
    }
}
