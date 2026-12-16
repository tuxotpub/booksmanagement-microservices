package org.tuxotpub.booksmanager.publication.domain

import java.time.LocalDate

/**
 * Publication aggregate (domain model, framework-free).
 *
 * [id] is the technical (database) id and never leaves this service; clients and author-service know a publication
 * by its [isbn] (set on creation, immutable).
 *
 * Authors are owned by author-service; a publication holds a copy of each referenced one ([Author]: ISNI + details).
 * A reference added by a client stays [ReferenceStatus.PENDING] (in [pendingAuthorIsnis]) until author-service
 * confirms it (saga, which also replaces the client's copy of the details by author-service's); if author-service
 * rejects it, it is removed again.
 */
data class Publication(
    val id: Long? = null,
    val isbn: String,
    val title: String? = null,
    val description: String? = null,
    val releaseDate: LocalDate? = null,
    val type: String? = null,
    /** All referenced authors, pending or confirmed, at most one per ISNI. */
    val authors: Set<Author> = emptySet(),
    /** The references still awaiting author-service's confirmation (subset of [authorIsnis]). */
    val pendingAuthorIsnis: Set<String> = emptySet()
) {
    init {
        require(authors.size == authorIsnis.size) {
            "Authors referenced twice: ${authors.groupBy {
                it.isni
            }.filterValues { it.size > 1 }.keys}"
        }
        require(authorIsnis.containsAll(pendingAuthorIsnis)) {
            "Pending authors ${pendingAuthorIsnis - authorIsnis} are not referenced"
        }
    }

    /** The ISNIs of the referenced authors, pending or confirmed (order kept). */
    val authorIsnis: Set<String> get() = authors.mapTo(LinkedHashSet()) { it.isni }

    /** Status of a referenced author (call only for ISNIs in [authorIsnis]). */
    fun statusOf(isni: String): ReferenceStatus =
        if (isni in pendingAuthorIsnis) ReferenceStatus.PENDING else ReferenceStatus.CONFIRMED

    /**
     * Adds a confirmed reference, or confirms a pending one (author-service linked it); a known author gets the
     * details of [author]. Idempotent.
     */
    fun addAuthor(author: Author): Publication {
        val byIsni = authors.associateByTo(LinkedHashMap()) { it.isni }
        byIsni[author.isni] = merged(byIsni[author.isni], author)
        return copy(
            authors = LinkedHashSet(byIsni.values),
            pendingAuthorIsnis =
                pendingAuthorIsnis - author.isni
        )
    }

    fun removeAuthor(isni: String): Publication = copy(
        authors = authors.filterTo(LinkedHashSet()) { it.isni != isni },
        pendingAuthorIsnis =
            pendingAuthorIsnis - isni
    )

    /**
     * author-service's current details of an author: replaces the copy if the author is referenced (its status is
     * kept), otherwise changes nothing.
     */
    fun refreshAuthor(author: Author): Publication = copy(authors = replaced(listOf(author)))

    /** Saga confirmation: those of [confirmed] that are pending become confirmed; the referenced ones get their details. */
    fun confirmAuthors(confirmed: Collection<Author>): Publication = copy(
        authors = replaced(confirmed),
        pendingAuthorIsnis =
            pendingAuthorIsnis - confirmed.mapTo(HashSet()) { it.isni }
    )

    /** Saga compensation: removes those of [isnis] that are still pending; confirmed ones are kept. */
    fun rejectAuthors(isnis: Set<String>): Publication {
        val rejected = pendingAuthorIsnis intersect isnis
        return copy(
            authors = authors.filterTo(LinkedHashSet()) {
                it.isni !in rejected
            },
            pendingAuthorIsnis =
                pendingAuthorIsnis - rejected
        )
    }

    /**
     * This publication as requested by a client, applied over [current] (null for a new publication): references
     * not in [current] are pending with the client's details; kept ones keep their status and their stored details
     * (author-service's, not the client's to change). Pending state in this object itself is ignored.
     * The identity ([id], [isbn]) is kept from [current].
     */
    fun requestedOver(current: Publication?): Publication {
        val known = current?.authors.orEmpty().associateBy { it.isni }
        val stillPending = current?.pendingAuthorIsnis.orEmpty()
        return copy(
            id = current?.id,
            isbn = current?.isbn ?: isbn,
            authors = authors.mapTo(LinkedHashSet()) { known[it.isni] ?: it },
            pendingAuthorIsnis = authorIsnis.filterTo(LinkedHashSet()) {
                it !in known ||
                    it in stillPending
            }
        )
    }

    /** [authors] with those also in [updates] replaced by them (an author without details doesn't replace). */
    private fun replaced(updates: Collection<Author>): Set<Author> {
        val byIsni = updates.associateBy { it.isni }
        return authors.mapTo(LinkedHashSet()) { merged(it, byIsni[it.isni]) }
    }

    private companion object {
        /** [update] over [stored]: an update without details (only its ISNI, e.g. from an older version) keeps the stored ones. */
        fun merged(stored: Author?, update: Author?): Author = when {
            update == null -> checkNotNull(stored)
            stored != null && update.name == null -> stored
            else -> update
        }
    }
}
