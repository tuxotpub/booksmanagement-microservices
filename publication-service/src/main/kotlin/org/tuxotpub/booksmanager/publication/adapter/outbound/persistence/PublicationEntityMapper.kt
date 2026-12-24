package org.tuxotpub.booksmanager.publication.adapter.outbound.persistence

import org.tuxotpub.booksmanager.publication.domain.AuthorReference
import org.tuxotpub.booksmanager.publication.domain.Isbn
import org.tuxotpub.booksmanager.publication.domain.Isni
import org.tuxotpub.booksmanager.publication.domain.Publication

/** Entity -> domain. */
fun PublicationEntity.toDomain(): Publication = Publication(
    id = id,
    isbn = Isbn(checkNotNull(isbn) { "Publication $id has no ISBN" }),
    title = title,
    description = description,
    releaseDate = releaseDate,
    type = type,
    authors = authors.mapNotNullTo(LinkedHashSet()) { row ->
        row.authorIsni?.let {
            AuthorReference(
                isni = Isni(it),
                name = row.name,
                surname = row.surname,
                email = row.email,
                status = row.status
            )
        }
    }
)

/** Projection -> domain; [references] are the publication's own reference rows. */
fun PublicationRow.toDomain(references: List<PublicationAuthorRow>): Publication = Publication(
    id = id,
    isbn = Isbn(isbn),
    title = title,
    description = description,
    releaseDate = releaseDate,
    type = type,
    authors = references.mapTo(LinkedHashSet()) {
        AuthorReference(
            isni = Isni(it.authorIsni),
            name = it.name,
            surname = it.surname,
            email = it.email,
            status = it.status
        )
    }
)

/**
 * Domain -> entity: copies [publication]'s state onto this (new or managed) entity.
 *
 * Author references are merged, not replaced: kept rows are updated in place (status and details), missing ones are
 * removed (orphanRemoval deletes them) and new ones are added. Keeping the managed rows avoids delete+insert churn
 * and keeps the Envers audit trail meaningful.
 */
fun PublicationEntity.updateFrom(publication: Publication): PublicationEntity {
    isbn = publication.isbn.value
    title = publication.title
    description = publication.description
    releaseDate = publication.releaseDate
    type = publication.type
    val wanted = publication.authors.associateByTo(LinkedHashMap()) { it.isni.value }
    authors.removeIf { it.authorIsni !in wanted }
    authors.forEach { row ->
        // what remains in wanted has no row yet
        wanted.remove(row.authorIsni)?.let {
            row.status = it.status
            row.setDetails(it)
        }
    }
    wanted.forEach { (isni, reference) ->
        authors.add(
            PublicationAuthorEntity(this, isni, reference.status).also { it.setDetails(reference) }
        )
    }
    return this
}
