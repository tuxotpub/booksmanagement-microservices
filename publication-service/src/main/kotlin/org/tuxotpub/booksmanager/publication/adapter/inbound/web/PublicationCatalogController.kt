package org.tuxotpub.booksmanager.publication.adapter.inbound.web

import org.springframework.cache.annotation.Cacheable
import org.springframework.web.bind.annotation.RestController
import org.tuxotpub.booksmanager.common.paging.PageQuery
import org.tuxotpub.booksmanager.common.web.PageDto
import org.tuxotpub.booksmanager.common.web.SortParameter
import org.tuxotpub.booksmanager.publication.application.port.inbound.PublicationQueryUseCase
import org.tuxotpub.booksmanager.publication.domain.Isbn
import org.tuxotpub.booksmanager.publication.domain.Isni

/**
 * Cache of [PublicationCatalogController.findByIsbn], key = the ISBN. The persistence adapter evicts by the same name.
 */
const val PUBLICATION_CACHE = "publications"

/**
 * Inbound REST adapter for everyone, signed in or not: browsing the publications (read only). Mappings, validation
 * and OpenAPI description are in [PublicationCatalogApi]. Changes are in [PublicationAdminController].
 */
@RestController
class PublicationCatalogController(private val publicationQueries: PublicationQueryUseCase) :
    PublicationCatalogApi {

    override fun findAll(page: Int, size: Int, sort: String?): PageDto<PublicationDto> {
        val query = PageQuery(page, size, SortParameter.parse(sort))
        return PageDto.of(publicationQueries.findAll(query), query) { it.toDto() }
    }

    @Cacheable(cacheNames = [PUBLICATION_CACHE], key = "#isbn.trim()")
    override fun findByIsbn(isbn: String): PublicationDto =
        publicationQueries.findByIsbn(Isbn(isbn.trim())).toDto()

    override fun findByAuthorIsni(
        isni: String,
        page: Int,
        size: Int,
        sort: String?
    ): PageDto<PublicationDto> {
        val query = PageQuery(page, size, SortParameter.parse(sort))
        return PageDto.of(publicationQueries.findByAuthorIsni(Isni(isni.trim()), query), query) {
            it.toDto()
        }
    }
}
