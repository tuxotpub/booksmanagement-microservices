package org.tuxotpub.booksmanager.publication.application.port.inbound

import org.tuxotpub.booksmanager.common.paging.PageQuery
import org.tuxotpub.booksmanager.common.paging.PageResult
import org.tuxotpub.booksmanager.publication.domain.Isbn
import org.tuxotpub.booksmanager.publication.domain.Isni
import org.tuxotpub.booksmanager.publication.domain.Publication

/**
 * Driving port: what the outside world (e.g. the REST adapter) can read about publications, without changing
 * anything. Changes are in [PublicationCommandUseCase]. Publications are identified by their ISBN; the technical id
 * stays inside the service.
 */
interface PublicationQueryUseCase {

    fun findByIsbn(isbn: Isbn): Publication

    /** One page of all publications, ordered by ISBN. */
    fun findAll(query: PageQuery): PageResult<Publication>

    /** One page of the publications of an author, ordered by ISBN. */
    fun findByAuthorIsni(isni: Isni, query: PageQuery): PageResult<Publication>
}
