package org.tuxotpub.booksmanager.publication.adapter.inbound.web

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping

/**
 * Contract of the librarians' publication administration, implemented by [PublicationAdminController]. The interface
 * holds everything that defines the HTTP API: paths, binding, validation (`@Valid` and constraints: Bean Validation
 * forbids them on overriding parameters, so they belong here only) and the OpenAPI description.
 */
@Tag(
    name = "Publication administration",
    description = "Create, edit and delete publications (librarians)"
)
@RequestMapping(PublicationAdminApi.PATH)
interface PublicationAdminApi {

    companion object {
        /**
         * Base path of the administration (librarians only), also used by `config/SecurityConfig` and
         * `config/OpenApiConfig`. Separate from [PublicationCatalogApi.PATH], so that the gateway and the security
         * filter chain can tell changes from reads by URL alone.
         */
        const val PATH = "/api/admin/books"
    }

    @Operation(
        summary = "Create a publication",
        description = "The ISBN is required and must not be used yet. " +
            "New author references are PENDING until the author service confirms or rejects them."
    )
    @PostMapping
    fun save(@Valid @RequestBody publication: PublicationDto): PublicationDto

    @Operation(
        summary = "Update a publication",
        description =
            "The publication is the one with the ISBN of the body (an ISBN cannot change)."
    )
    @PutMapping
    fun update(@Valid @RequestBody publication: PublicationDto): PublicationDto

    @Operation(summary = "Delete a publication")
    @DeleteMapping("{isbn}")
    fun deleteByIsbn(@PathVariable @NotBlank @Size(max = MAX_LENGTH) isbn: String): Boolean
}
