package org.tuxotpub.booksmanager.publication.adapter.inbound.web

import org.tuxotpub.booksmanager.publication.domain.AuthorReference
import org.tuxotpub.booksmanager.publication.domain.Isbn
import org.tuxotpub.booksmanager.publication.domain.Isni
import org.tuxotpub.booksmanager.publication.domain.Publication

/**
 * DTO -> domain (call it on a validated DTO: `@Valid`). Text fields, also of the references, are trimmed (the use
 * cases get them as stored); reference status is ignored: all are pending, the default (an update
 * keeps that of stored ones: [Publication.requestedOver]).
 */
fun PublicationDto.toDomain(): Publication = Publication(
    isbn = Isbn(requireNotNull(isbn) { "isbn: validated by @NotBlank" }.trim()),
    title = title?.trim(),
    description = description?.trim(),
    releaseDate = releaseDate,
    type = type?.trim(),
    authors = authors.orEmpty()
        .mapNotNullTo(LinkedHashSet()) { ref ->
            ref.isni?.let {
                AuthorReference(
                    isni = Isni(it.trim()),
                    name = ref.name?.trim(),
                    surname = ref.surname?.trim(),
                    email = ref.email?.trim()
                )
            }
        }
)

/** Domain -> DTO. */
fun Publication.toDto(): PublicationDto = PublicationDto(
    isbn = isbn.value,
    title = title,
    description = description,
    releaseDate = releaseDate,
    type = type,
    authors = authors.map {
        AuthorRefDto(it.isni.value, it.name, it.surname, it.email, it.status)
    }
)
