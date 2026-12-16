package org.tuxotpub.booksmanager.publication.adapter.outbound.persistence

import org.tuxotpub.booksmanager.publication.domain.Author
import org.tuxotpub.booksmanager.publication.domain.Publication
import org.tuxotpub.booksmanager.publication.domain.ReferenceStatus

/** Entity -> domain. */
fun PublicationEntity.toDomain(): Publication = Publication(
    id = id,
    isbn = checkNotNull(isbn) { "Publication $id has no ISBN" },
    title = title,
    description = description,
    releaseDate = releaseDate,
    type = type,
    authors = authors.mapNotNullTo(LinkedHashSet()) { row ->
        row.authorIsni?.let { Author(it, row.name, row.surname, row.email) }
    },
    pendingAuthorIsnis = authors.filter {
        it.status == ReferenceStatus.PENDING
    }.mapNotNullTo(LinkedHashSet()) { it.authorIsni }
)

/** Projection -> domain; [references] are the publication's own reference rows. */
fun PublicationRow.toDomain(references: List<PublicationAuthorRow>): Publication = Publication(
    id = id,
    isbn = isbn,
    title = title,
    description = description,
    releaseDate = releaseDate,
    type = type,
    authors = references.mapTo(LinkedHashSet()) {
        Author(it.authorIsni, it.name, it.surname, it.email)
    },
    pendingAuthorIsnis = references.filter {
        it.status == ReferenceStatus.PENDING
    }.mapTo(LinkedHashSet()) { it.authorIsni }
)

/**
 * Domain -> entity: copies [publication]'s state onto this (new or managed) entity.
 *
 * Author references are merged, not replaced: kept rows are updated in place (status and details), missing ones are
 * removed (orphanRemoval deletes them) and new ones are added. Keeping the managed rows avoids delete+insert churn
 * and keeps the Envers audit trail meaningful.
 */
fun PublicationEntity.updateFrom(publication: Publication): PublicationEntity {
    isbn = publication.isbn
    title = publication.title
    description = publication.description
    releaseDate = publication.releaseDate
    type = publication.type
    val wanted = publication.authors.associateBy { it.isni }
    authors.removeIf { it.authorIsni !in wanted }
    authors.forEach { row ->
        row.authorIsni?.let {
            row.status = publication.statusOf(it)
            row.setDetails(wanted.getValue(it))
        }
    }
    val present = authors.mapNotNullTo(HashSet()) { it.authorIsni }
    wanted.values.filterNot { it.isni in present }.forEach { author ->
        authors.add(
            PublicationAuthorEntity(this, author.isni, publication.statusOf(author.isni)).also {
                it.setDetails(author)
            }
        )
    }
    return this
}
