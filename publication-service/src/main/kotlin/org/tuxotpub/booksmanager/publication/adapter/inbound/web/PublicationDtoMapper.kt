package org.tuxotpub.booksmanager.publication.adapter.inbound.web

import org.tuxotpub.booksmanager.publication.domain.Author
import org.tuxotpub.booksmanager.publication.domain.Publication

/**
 * DTO -> domain (call it on a validated DTO: `@Valid`). Text fields, also of the references, are trimmed (the use
 * cases get them as stored); duplicate ISNIs collapse (the first wins); reference status is ignored (the service sets
 * it).
 */
fun PublicationDto.toDomain(): Publication = Publication(
    isbn = requireNotNull(isbn) { "isbn: validated by @NotBlank" }.trim(),
    title = title?.trim(),
    description = description?.trim(),
    releaseDate = releaseDate,
    type = type?.trim(),
    authors = authors.orEmpty()
        .mapNotNull { ref ->
            ref.isni?.let {
                Author(it.trim(), ref.name?.trim(), ref.surname?.trim(), ref.email?.trim())
            }
        }
        .distinctBy { it.isni }
        .toCollection(LinkedHashSet())
)

/** Domain -> DTO. */
fun Publication.toDto(): PublicationDto = PublicationDto(
    isbn = isbn,
    title = title,
    description = description,
    releaseDate = releaseDate,
    type = type,
    authors = authors.map {
        AuthorRefDto(it.isni, it.name, it.surname, it.email, statusOf(it.isni))
    }
)
