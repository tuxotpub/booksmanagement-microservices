package org.tuxotpub.booksmanager.publication.adapter.inbound.web

import com.fasterxml.jackson.annotation.JsonFormat
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.time.LocalDate
import org.tuxotpub.booksmanager.publication.domain.ReferenceStatus

/** Column length of the text fields (`varchar(255)`). */
const val MAX_LENGTH = 255

/**
 * REST representation of a publication (request and response body). The publication is identified by its [isbn]
 * (required; on update it names the publication to change and cannot be changed itself); the database id is not
 * exposed.
 */
data class PublicationDto(
    @field:NotBlank
    @field:Size(max = MAX_LENGTH)
    val isbn: String? = null,
    @field:NotBlank
    @field:Size(max = MAX_LENGTH)
    val title: String? = null,
    @field:Size(max = MAX_LENGTH)
    val description: String? = null,
    @field:JsonFormat(pattern = "dd.MM.yyyy")
    val releaseDate: LocalDate? = null,
    @field:Size(max = MAX_LENGTH)
    val type: String? = null,
    /** May be missing or empty: a publication without authors. An ISNI may occur only once. */
    @field:Valid
    @field:UniqueIsnis
    val authors: List<AuthorRefDto>? = null
)

/**
 * An author of author-service referenced by a publication: its ISNI and its details, validated like author-service's
 * own author. author-service owns the details: the client's are taken only for a new (pending) reference and replaced
 * by author-service's when it confirms it; for a kept reference they are ignored.
 */
data class AuthorRefDto(
    @field:NotBlank
    @field:Size(max = MAX_LENGTH)
    val isni: String? = null,
    @field:NotBlank
    @field:Size(max = MAX_LENGTH)
    val name: String? = null,
    @field:NotBlank
    @field:Size(max = MAX_LENGTH)
    val surname: String? = null,
    @field:NotBlank
    @field:Size(max = MAX_LENGTH)
    val email: String? = null,
    /**
     * Response only (accepted but ignored on input): PENDING until author-service confirmed (CONFIRMED) or rejected
     * (REJECTED, unknown there) the reference.
     */
    val status: ReferenceStatus? = null
)
