package org.tuxotpub.booksmanager.publication.domain

import java.time.LocalDate

/**
 * Domain event: the author references, or the details, of the publication with ISBN [publicationIsbn] changed.
 *
 * Carries the difference, so the receiver (author-service) can apply it idempotently: add the publication (with its
 * details [title], [description], [releaseDate], [type]) to every author in [addedAuthorIsnis], remove it from every
 * one in [removedAuthorIsnis] and refresh its details on every one in [keptAuthorIsnis] (the unchanged references,
 * only listed when the details changed). Only public keys (ISBN, ISNI), never database ids.
 */
data class PublicationAuthorsChanged(
    val publicationIsbn: String,
    val title: String? = null,
    val description: String? = null,
    val releaseDate: LocalDate? = null,
    val type: String? = null,
    val addedAuthorIsnis: Set<String> = emptySet(),
    val removedAuthorIsnis: Set<String> = emptySet(),
    val keptAuthorIsnis: Set<String> = emptySet()
) {
    /** Nothing for the receiver to do. */
    fun isEmpty(): Boolean =
        addedAuthorIsnis.isEmpty() && removedAuthorIsnis.isEmpty() && keptAuthorIsnis.isEmpty()

    companion object {
        /**
         * The change from [before] to [after] (null `before` = created, null `after` = deleted; not both). The kept
         * references are listed only if the publication's details changed.
         */
        fun of(before: Publication?, after: Publication?): PublicationAuthorsChanged {
            val current = after ?: requireNotNull(before) { "before or after" }
            val beforeIsnis = before?.authorIsnis.orEmpty()
            val afterIsnis = after?.authorIsnis.orEmpty()
            val detailsChanged =
                before != null && after != null && before.details() != after.details()
            return PublicationAuthorsChanged(
                publicationIsbn = current.isbn,
                title = current.title,
                description = current.description,
                releaseDate = current.releaseDate,
                type = current.type,
                addedAuthorIsnis = afterIsnis - beforeIsnis,
                removedAuthorIsnis = beforeIsnis - afterIsnis,
                keptAuthorIsnis =
                    if (detailsChanged) afterIsnis intersect beforeIsnis else emptySet()
            )
        }

        private fun Publication.details() = listOf(title, description, releaseDate, type)
    }
}
