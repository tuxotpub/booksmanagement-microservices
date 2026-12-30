package org.tuxotpub.booksmanager.publication.domain

import java.time.LocalDate
import org.mockito.kotlin.argThat

/** An argument with the same state as [expected], not only the same ISBN (all that `equals` compares). */
fun sameState(expected: Publication): Publication = argThat { hasSameStateAs(expected) }

/** Test data: a publication in which exactly the references [pendingAuthorIsnis] are pending. */
fun publicationOf(
    id: Long? = null,
    isbn: String,
    title: String? = null,
    description: String? = null,
    releaseDate: LocalDate? = null,
    type: String? = null,
    authors: Set<AuthorReference> = emptySet(),
    pendingAuthorIsnis: Set<Isni> = emptySet()
): Publication = Publication(
    id = id,
    isbn = Isbn(isbn),
    title = title,
    description = description,
    releaseDate = releaseDate,
    type = type,
    authors = authors.withPending(pendingAuthorIsnis)
)

/** Test data: a copy with the given properties replaced. */
fun Publication.copy(
    id: Long? = this.id,
    releaseDate: LocalDate? = this.releaseDate,
    authors: Set<AuthorReference> = this.authors,
    pendingAuthorIsnis: Set<Isni> = authors.filter { it.isPending }.mapTo(HashSet()) { it.isni }
): Publication = Publication(
    id = id,
    isbn = isbn,
    title = title,
    description = description,
    releaseDate = releaseDate,
    type = type,
    authors = authors.withPending(pendingAuthorIsnis)
)

/** Test data: a copy in which the references [isnis] are rejected, the others unchanged. */
fun Publication.withRejected(isnis: Set<Isni>): Publication = Publication(
    id = id,
    isbn = isbn,
    title = title,
    description = description,
    releaseDate = releaseDate,
    type = type,
    authors = authors.mapTo(LinkedHashSet()) { if (it.isni in isnis) it.rejected() else it }
)

/** The ISNIs of the pending references, in order. */
val Publication.pendingAuthorIsnis: List<String>
    get() = authors.filter { it.isPending }.map { it.isni.value }

/** The ISBNs as value objects, order kept. */
fun isbns(vararg isbns: String): Set<Isbn> = isbns.mapTo(LinkedHashSet(), ::Isbn)

private fun Set<AuthorReference>.withPending(isnis: Set<Isni>): Set<AuthorReference> =
    mapTo(LinkedHashSet()) { if (it.isni in isnis) it.pending() else it.confirmed() }
