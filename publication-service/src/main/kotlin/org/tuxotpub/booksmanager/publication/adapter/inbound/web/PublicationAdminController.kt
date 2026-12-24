package org.tuxotpub.booksmanager.publication.adapter.inbound.web

import org.springframework.web.bind.annotation.RestController
import org.tuxotpub.booksmanager.publication.application.port.inbound.PublicationCommandUseCase
import org.tuxotpub.booksmanager.publication.domain.Isbn

/**
 * Inbound REST adapter for librarians: managing publications (`config/SecurityConfig` admits librarians only).
 * Mappings, validation and OpenAPI description are in [PublicationAdminApi]. Reads are in [PublicationCatalogController].
 */
@RestController
class PublicationAdminController(private val publicationCommands: PublicationCommandUseCase) :
    PublicationAdminApi {

    override fun save(publication: PublicationDto): PublicationDto =
        publicationCommands.save(publication.toDomain()).toDto()

    override fun update(publication: PublicationDto): PublicationDto =
        publicationCommands.update(publication.toDomain()).toDto()

    override fun deleteByIsbn(isbn: String): Boolean {
        publicationCommands.deleteByIsbn(Isbn(isbn.trim()))
        return true
    }
}
