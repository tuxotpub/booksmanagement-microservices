package org.tuxotpub.booksmanager.publication.domain

import java.time.LocalDate

/**
 * Publication aggregate (domain model, framework-free).
 *
 * [id] is the technical (database) id and never leaves this service; clients and author-service know a publication
 * by its [isbn] (set on creation, immutable).
 *
 * Authors are owned by author-service; a publication holds an [AuthorReference] (ISNI, copy of the details, status) to
 * each. A reference added by a client stays [ReferenceStatus.PENDING] until author-service confirms it (saga, which
 * also replaces the client's copy of the details by author-service's); if author-service rejects it, it stays as
 * [ReferenceStatus.REJECTED] until a client removes it or author-service links it after all.
 *
 * An entity, not a value: two publications are equal if they have the same ISBN, whatever their other state. Compare
 * the state with [hasSameStateAs]. Every change returns a new instance.
 */
class Publication(
    val id: Long? = null,
    val isbn: Isbn,
    val title: String? = null,
    val description: String? = null,
    val releaseDate: LocalDate? = null,
    val type: String? = null,
    /** All references, whatever their status, one per ISNI; none by default. */
    val authors: Set<AuthorReference> = emptySet()
) {
    /** The ISNIs of the referenced authors, whatever their status (order kept). */
    val authorIsnis: Set<Isni> get() = authors.mapTo(LinkedHashSet()) { it.isni }

    /** Whether there is a pending or confirmed reference; a rejected one links nothing. */
    val hasLinkedAuthors: Boolean get() = authors.any { !it.isRejected }

    /**
     * Adds a confirmed reference, or confirms a pending or rejected one (author-service linked it); a known author
     * gets the details of [author]. Idempotent.
     */
    fun addAuthor(author: AuthorReference): Publication {
        val byIsni = authors.associateByTo(LinkedHashMap()) { it.isni }
        val updated = byIsni[author.isni]?.withDetailsOf(author) ?: author
        byIsni[author.isni] = updated.confirmed()
        return withAuthors(byIsni.values)
    }

    fun removeAuthor(isni: Isni): Publication = withAuthors(authors.filter { it.isni != isni })

    /**
     * author-service's current details of an author: replaces the copy if the author is referenced (its status is
     * kept), otherwise changes nothing.
     */
    fun refreshAuthor(author: AuthorReference): Publication =
        withAuthors(authors.map { if (it == author) it.withDetailsOf(author) else it })

    /** Saga confirmation: those of [confirmed] that are referenced become confirmed and get their details. */
    fun confirmAuthors(confirmed: Collection<AuthorReference>): Publication {
        val updates = confirmed.associateBy { it.isni }
        return withAuthors(
            authors.map { stored ->
                updates[stored.isni]?.let { stored.withDetailsOf(it).confirmed() } ?: stored
            }
        )
    }

    /** Saga compensation: those of [isnis] that are still pending become rejected; confirmed ones stay confirmed. */
    fun rejectAuthors(isnis: Set<Isni>): Publication =
        withAuthors(authors.map { if (it.isPending && it.isni in isnis) it.rejected() else it })

    /**
     * This publication as requested by a client, applied over the stored publication [current]: references
     * not in [current] are pending with the client's details; kept ones keep their status and their stored details
     * (author-service's, not the client's to change). The status in this object itself is ignored.
     * The identity ([id], [isbn]) is kept from [current].
     */
    fun requestedOver(current: Publication): Publication {
        val known = current.authors.associateBy { it.isni }
        return Publication(
            id = current.id,
            isbn = current.isbn,
            title = title,
            description = description,
            releaseDate = releaseDate,
            type = type,
            authors = authors.mapTo(LinkedHashSet()) { known[it.isni] ?: it.pending() }
        )
    }

    /**
     * Whether all properties are equal, not only the ISBN, and the references have the same state (their order is
     * ignored).
     */
    fun hasSameStateAs(other: Publication): Boolean = id == other.id &&
        isbn == other.isbn &&
        title == other.title &&
        description == other.description &&
        releaseDate == other.releaseDate &&
        type == other.type &&
        hasSameAuthorsAs(other)

    /** Not `authors == other.authors`: that compares only the ISNIs. */
    private fun hasSameAuthorsAs(other: Publication): Boolean {
        val others = other.authors.associateBy { it.isni }
        return authors.size == others.size &&
            authors.all { author -> others[author.isni]?.hasSameStateAs(author) == true }
    }

    /** Same publication: same ISBN. */
    override fun equals(other: Any?): Boolean =
        this === other || (other is Publication && isbn == other.isbn)

    override fun hashCode(): Int = isbn.hashCode()

    override fun toString(): String =
        "Publication(id=$id, isbn=$isbn, title=$title, description=$description, " +
            "releaseDate=$releaseDate, type=$type, authors=$authors)"

    private fun withAuthors(authors: Collection<AuthorReference>): Publication = Publication(
        id = id,
        isbn = isbn,
        title = title,
        description = description,
        releaseDate = releaseDate,
        type = type,
        authors = LinkedHashSet(authors)
    )
}
