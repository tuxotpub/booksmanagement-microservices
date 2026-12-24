package org.tuxotpub.booksmanager.publication.application.port.inbound

import org.tuxotpub.booksmanager.publication.domain.Isbn
import org.tuxotpub.booksmanager.publication.domain.Publication

/**
 * Driving port: the changes the outside world (e.g. the REST adapter) can make to publications. Reads are in
 * [PublicationQueryUseCase]. Publications are identified by their ISBN; the technical id stays inside the service.
 */
interface PublicationCommandUseCase {

    /** Creates a new publication (no id, its references pending) with an ISBN not used yet. */
    fun save(publication: Publication): Publication

    /**
     * Replaces the state (including author references) of the existing publication with [Publication.isbn] (which
     * cannot change).
     */
    fun update(publication: Publication): Publication

    fun deleteByIsbn(isbn: Isbn)
}
