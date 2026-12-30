package org.tuxotpub.booksmanager.publication.domain

import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class PublicationTest {

    @Test
    fun addAuthor_isIdempotentAndKeepsOrder() {
        val publication = publicationOf(
            isbn = "i"
        ).addAuthor(author("c")).addAuthor(author("a")).addAuthor(author("c"))
        assertThat(publication.authorIsnis.map { it.value }).containsExactly("c", "a")
        assertThat(publication.authors)
            .usingRecursiveFieldByFieldElementComparator()
            .containsExactly(author("c"), author("a"))
    }

    @Test
    fun addAuthor_takesTheNewDetailsUnlessItHasNone() {
        val renamed = authorOf("a", "renamed")
        val publication = publicationOf(isbn = "i", authors = authors("a"))
        assertThat(publication.addAuthor(renamed).authors)
            .usingRecursiveFieldByFieldElementComparator()
            .containsExactly(renamed)
        // an ISNI without details (message of an older version) keeps the stored copy
        assertThat(publication.addAuthor(authorOf("a")).authors)
            .usingRecursiveFieldByFieldElementComparator()
            .containsExactly(author("a"))
    }

    @Test
    fun anIsniIsReferencedOnlyOnce() {
        // references with the same ISNI are equal, whatever their details: a set can't hold both
        assertThat(
            publicationOf(isbn = "i", authors = setOf(author("a"), authorOf("a", "other"))).authors
        ).hasSize(1)
    }

    @Test
    fun removeAuthor() {
        val publication = publicationOf(
            isbn = "i",
            authors = authors("a", "b")
        ).removeAuthor(Isni("a"))
        assertThat(publication.authors)
            .usingRecursiveFieldByFieldElementComparator()
            .containsExactly(author("b"))
    }

    @Test
    fun refreshAuthor_replacesTheCopyOfReferencedAuthorOnly() {
        val renamed = authorOf("a", "renamed")
        val publication =
            publicationOf(isbn = "i", authors = authors("a", "b"), pendingAuthorIsnis = isnis("a"))
        val refreshed = publication.refreshAuthor(renamed)
        assertThat(refreshed.authors)
            .usingRecursiveFieldByFieldElementComparator()
            .containsExactly(renamed.pending(), author("b"))
        assertThat(refreshed.pendingAuthorIsnis).containsExactly("a")
        assertThat(
            publication.refreshAuthor(author("z"))
        ).usingRecursiveComparison().isEqualTo(publication)
    }

    @Test
    fun requestedOver_newReferencesArePendingKeptOnesKeepTheirStatusAndStoredDetails() {
        val current =
            publicationOf(1, "i", authors = authors("a", "b", "c"), pendingAuthorIsnis = isnis("c"))
        val clientB = authorOf("b", "client's name")
        val requested = publicationOf(
            isbn = "i",
            authors = setOf(clientB, author("c"), author("d")),
            pendingAuthorIsnis = isnis("b")
        )
            .requestedOver(current)
        // b stays confirmed, c stays pending, d is new
        assertThat(requested.pendingAuthorIsnis).containsExactly("c", "d")
        assertThat(requested.authors)
            .usingRecursiveFieldByFieldElementComparator()
            .containsExactly(author("b"), author("c").pending(), author("d").pending())
    }

    @Test
    fun requestedOver_keepsTheIdentityOfTheStoredPublication() {
        val requested = publicationOf(99, "other").requestedOver(publicationOf(7, "i"))
        assertThat(requested.id).isEqualTo(7L)
        assertThat(requested.isbn).isEqualTo(Isbn("i"))
    }

    @Test
    fun confirmAndReject() {
        val x =
            publicationOf(
                isbn = "i",
                authors = authors("a", "b", "c"),
                pendingAuthorIsnis = isnis("b", "c")
            )
        assertThat(x.authors.map { it.status }).containsExactly(
            ReferenceStatus.CONFIRMED,
            ReferenceStatus.PENDING,
            ReferenceStatus.PENDING
        )
        assertThat(x.confirmAuthors(authors("b", "z")).pendingAuthorIsnis).containsExactly("c")
        // only pending references are compensated: a stays confirmed
        val rejected = x.rejectAuthors(isnis("a", "c"))
        assertThat(rejected.authors.map { it.status }).containsExactly(
            ReferenceStatus.CONFIRMED,
            ReferenceStatus.PENDING,
            ReferenceStatus.REJECTED
        )
        assertThat(rejected.rejectAuthors(isnis("a", "c")).hasSameStateAs(rejected)).isTrue()
    }

    @Test
    fun rejectedAuthor_isKeptByAnUpdateAndConfirmedByLaterLink() {
        val linked = publicationOf(isbn = "i", authors = authors("a", "b"))
        val rejected = linked.withRejected(isnis("b"))
        assertThat(linked.requestedOver(rejected).hasSameStateAs(rejected)).isTrue()
        assertThat(rejected.addAuthor(author("b")).hasSameStateAs(linked)).isTrue()
    }

    @Test
    fun hasLinkedAuthors_ignoresRejectedOnes() {
        val linked = publicationOf(isbn = "i", authors = authors("a"))
        assertThat(linked.hasLinkedAuthors).isTrue()
        assertThat(linked.copy(pendingAuthorIsnis = isnis("a")).hasLinkedAuthors).isTrue()
        assertThat(linked.withRejected(isnis("a")).hasLinkedAuthors).isFalse()
        assertThat(publicationOf(isbn = "i").hasLinkedAuthors).isFalse()
    }

    @Test
    fun confirmAuthors_takesTheConfirmedDetails() {
        val confirmed = authorOf("b", "real", "name", "real@test.com")
        val x = publicationOf(
            isbn = "i",
            authors = authors("a", "b"),
            pendingAuthorIsnis = isnis("b")
        ).confirmAuthors(listOf(confirmed))
        assertThat(x.authors)
            .usingRecursiveFieldByFieldElementComparator()
            .containsExactly(author("a"), confirmed)
        assertThat(x.pendingAuthorIsnis).isEmpty()
    }

    @Test
    fun addConfirmsAndRemoveDropsPendingState() {
        val x =
            publicationOf(
                isbn = "i",
                authors = authors("a", "b"),
                pendingAuthorIsnis = isnis("a", "b")
            )
        assertThat(x.addAuthor(author("a")).pendingAuthorIsnis).containsExactly("b")
        assertThat(
            x.removeAuthor(Isni("b"))
        ).usingRecursiveComparison().isEqualTo(
            publicationOf(isbn = "i", authors = authors("a"), pendingAuthorIsnis = isnis("a"))
        )
    }

    @Test
    fun equality_isTheIsbnOnly() {
        val publication = publicationOf(1, "i", "t", authors = authors("a"))
        val changed =
            publicationOf(2, "i", "x", authors = authors("b"), pendingAuthorIsnis = isnis("b"))
        assertThat(changed).isEqualTo(publication).hasSameHashCodeAs(publication)
        assertThat(publicationOf(1, "other", "t", authors = authors("a"))).isNotEqualTo(publication)
    }

    @Test
    fun hasSameStateAs_comparesEveryProperty() {
        val date = LocalDate.of(2020, 1, 2)
        val refs = authors("a", "b")
        val pending = isnis("a")
        val publication = publicationOf(1, "i", "t", "d", date, "book", refs, pending)
        // the order of the references doesn't matter
        val reordered =
            publicationOf(1, "i", "t", "d", date, "book", authors("b", "a"), pending)
        assertThat(publication.hasSameStateAs(reordered)).isTrue()
        val different = listOf(
            publicationOf(2, "i", "t", "d", date, "book", refs, pending),
            publicationOf(1, "x", "t", "d", date, "book", refs, pending),
            publicationOf(1, "i", "x", "d", date, "book", refs, pending),
            publicationOf(1, "i", "t", "x", date, "book", refs, pending),
            publicationOf(1, "i", "t", "d", null, "book", refs, pending),
            publicationOf(1, "i", "t", "d", date, "x", refs, pending),
            publicationOf(1, "i", "t", "d", date, "book", authors("a"), pending),
            publicationOf(1, "i", "t", "d", date, "book", authors("a", "c"), pending),
            // the same ISNIs, but another status or other details
            publicationOf(1, "i", "t", "d", date, "book", refs, emptySet()),
            publicationOf(
                1,
                "i",
                "t",
                "d",
                date,
                "book",
                setOf(author("a"), authorOf("b", "x")),
                pending
            )
        )
        assertThat(different.filter { publication.hasSameStateAs(it) }).isEmpty()
    }

    @Test
    fun hasNoAuthorsByDefault() {
        assertThat(publicationOf(isbn = "i").authors).isEmpty()
        assertThat(Publication(isbn = Isbn("i")).authors).isEmpty()
    }
}
