package org.tuxotpub.booksmanager.publication.adapter.inbound.web

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.tuxotpub.booksmanager.common.web.PageDto
import org.tuxotpub.booksmanager.common.web.SortParameter

/** Values of the `sort` parameter: a sortable property of [PublicationDto], optionally with a direction. */
const val PUBLICATION_SORT = "(isbn|title|releaseDate|type)" + SortParameter.DIRECTION

private const val SORT_DESCRIPTION =
    "ordered by `sort` (`isbn`, `title`, `releaseDate` or `type`, optionally " +
        "followed by `,asc` or `,desc`; empty values last), then by ISBN; by ISBN only without `sort`."

/**
 * Contract of the public publication catalog (read only), implemented by [PublicationCatalogController]. The
 * interface holds everything that defines the HTTP API: paths, binding, validation constraints and the OpenAPI
 * description; the controller only delegates to the use case. Bean Validation forbids constraints on overriding
 * parameters, so they belong here only.
 */
@Tag(
    name = "Publication catalog",
    description = "Browse books and magazines and their author references (public)"
)
@RequestMapping(PublicationCatalogApi.PATH)
interface PublicationCatalogApi {

    companion object {
        /**
         * Base path of the public catalog, also used by `config/OpenApiConfig`. Separate from
         * [PublicationAdminApi.PATH], so that the gateway and the security filter chain can tell reads from changes by
         * URL alone.
         */
        const val PATH = "/api/books"
    }

    @Operation(summary = "List all publications", description = "One page, $SORT_DESCRIPTION")
    @GetMapping
    fun findAll(
        @RequestParam(defaultValue = "0") @Min(0) @Max(PageDto.MAX_PAGE.toLong()) page: Int,
        @RequestParam(
            defaultValue = "${PageDto.DEFAULT_SIZE}"
        ) @Min(1) @Max(PageDto.MAX_SIZE.toLong()) size: Int,
        @RequestParam(
            required = false
        ) @Pattern(regexp = PUBLICATION_SORT, message = SortParameter.MESSAGE) sort: String?
    ): PageDto<PublicationDto>

    @Operation(summary = "Get a publication by ISBN")
    @GetMapping("{isbn}")
    fun findByIsbn(@PathVariable @NotBlank @Size(max = MAX_LENGTH) isbn: String): PublicationDto

    @Operation(
        summary = "List the publications of an author",
        description = "One page, $SORT_DESCRIPTION"
    )
    @GetMapping("/author/{isni}")
    fun findByAuthorIsni(
        @PathVariable @NotBlank @Size(max = MAX_LENGTH) isni: String,
        @RequestParam(defaultValue = "0") @Min(0) @Max(PageDto.MAX_PAGE.toLong()) page: Int,
        @RequestParam(
            defaultValue = "${PageDto.DEFAULT_SIZE}"
        ) @Min(1) @Max(PageDto.MAX_SIZE.toLong()) size: Int,
        @RequestParam(
            required = false
        ) @Pattern(regexp = PUBLICATION_SORT, message = SortParameter.MESSAGE) sort: String?
    ): PageDto<PublicationDto>
}
