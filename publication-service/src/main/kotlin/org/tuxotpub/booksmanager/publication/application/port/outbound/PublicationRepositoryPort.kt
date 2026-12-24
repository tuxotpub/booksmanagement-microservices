package org.tuxotpub.booksmanager.publication.application.port.outbound

import org.tuxotpub.booksmanager.common.paging.PageQuery
import org.tuxotpub.booksmanager.common.paging.PageResult
import org.tuxotpub.booksmanager.publication.domain.Isbn
import org.tuxotpub.booksmanager.publication.domain.Isni
import org.tuxotpub.booksmanager.publication.domain.Publication

/** Driven port: persistence of [Publication]s, implemented by an outbound adapter. */
interface PublicationRepositoryPort {

    /** Inserts when [Publication.id] is null, otherwise updates the stored publication in place. */
    fun save(publication: Publication): Publication

    fun findByIsbn(isbn: Isbn): Publication?

    /** One page of all publications, ordered by ISBN. */
    fun findAll(query: PageQuery): PageResult<Publication>

    /** One page of the publications of an author, ordered by ISBN. */
    fun findByAuthorIsni(isni: Isni, query: PageQuery): PageResult<Publication>

    fun deleteByIsbn(isbn: Isbn)
}
