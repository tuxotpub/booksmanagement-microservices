package org.tuxotpub.booksmanager.publication.domain

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class PublicationTest {

    @Test
    fun addAuthor_isIdempotentAndKeepsOrder() {
        val publication = Publication(
            isbn = "i"
        ).addAuthor(author("c")).addAuthor(author("a")).addAuthor(author("c"))
        assertThat(publication.authorIsnis).containsExactly("c", "a")
        assertThat(publication.authors).containsExactly(author("c"), author("a"))
    }

    @Test
    fun addAuthor_takesTheNewDetailsUnlessItHasNone() {
        val renamed = Author("a", "renamed")
        val publication = Publication(isbn = "i", authors = authors("a"))
        assertThat(publication.addAuthor(renamed).authors).containsExactly(renamed)
        // an ISNI without details (message of an older version) keeps the stored copy
        assertThat(publication.addAuthor(Author("a")).authors).containsExactly(author("a"))
    }

    @Test
    fun authorsMustBeUniqueByIsni() {
        assertThrows<IllegalArgumentException> {
            Publication(isbn = "i", authors = setOf(author("a"), Author("a", "other")))
        }
    }

    @Test
    fun removeAuthor() {
        val publication = Publication(isbn = "i", authors = authors("a", "b")).removeAuthor("a")
        assertThat(publication.authors).containsExactly(author("b"))
    }

    @Test
    fun refreshAuthor_replacesTheCopyOfAReferencedAuthorOnly() {
        val renamed = Author("a", "renamed")
        val publication =
            Publication(isbn = "i", authors = authors("a", "b"), pendingAuthorIsnis = setOf("a"))
        val refreshed = publication.refreshAuthor(renamed)
        assertThat(refreshed.authors).containsExactly(renamed, author("b"))
        assertThat(refreshed.pendingAuthorIsnis).containsExactly("a")
        assertThat(publication.refreshAuthor(author("z"))).isEqualTo(publication)
    }

    @Test
    fun requestedOver_newReferencesArePendingKeptOnesKeepTheirStatusAndStoredDetails() {
        val current =
            Publication(1, "i", authors = authors("a", "b", "c"), pendingAuthorIsnis = setOf("c"))
        val clientB = Author("b", "client's name")
        val requested = Publication(
            isbn = "i",
            authors = setOf(clientB, author("c"), author("d")),
            pendingAuthorIsnis = setOf("b")
        )
            .requestedOver(current)
        // b stays confirmed, c stays pending, d is new
        assertThat(requested.pendingAuthorIsnis).containsExactly("c", "d")
        assertThat(requested.authors).containsExactly(author("b"), author("c"), author("d"))
        assertThat(
            Publication(isbn = "i", authors = authors("e")).requestedOver(null).pendingAuthorIsnis
        ).containsExactly("e")
    }

    @Test
    fun requestedOver_keepsTheIdentityOfTheStoredPublication() {
        val requested = Publication(99, "other").requestedOver(Publication(7, "i"))
        assertThat(requested.id).isEqualTo(7L)
        assertThat(requested.isbn).isEqualTo("i")
        assertThat(Publication(99, "new").requestedOver(null)).isEqualTo(Publication(isbn = "new"))
    }

    @Test
    fun confirmAndReject() {
        val x =
            Publication(
                isbn = "i",
                authors = authors("a", "b", "c"),
                pendingAuthorIsnis = setOf("b", "c")
            )
        assertThat(x.statusOf("a")).isEqualTo(ReferenceStatus.CONFIRMED)
        assertThat(x.statusOf("b")).isEqualTo(ReferenceStatus.PENDING)
        assertThat(x.confirmAuthors(authors("b", "z")).pendingAuthorIsnis).containsExactly("c")
        // only pending references are compensated: a is confirmed and stays
        assertThat(x.rejectAuthors(setOf("a", "c")))
            .isEqualTo(
                Publication(
                    isbn = "i",
                    authors = authors("a", "b"),
                    pendingAuthorIsnis = setOf("b")
                )
            )
    }

    @Test
    fun confirmAuthors_takesTheConfirmedDetails() {
        val confirmed = Author("b", "real", "name", "real@test.com")
        val x = Publication(
            isbn = "i",
            authors = authors("a", "b"),
            pendingAuthorIsnis = setOf("b")
        ).confirmAuthors(listOf(confirmed))
        assertThat(x.authors).containsExactly(author("a"), confirmed)
        assertThat(x.pendingAuthorIsnis).isEmpty()
    }

    @Test
    fun addConfirmsAndRemoveDropsPendingState() {
        val x =
            Publication(
                isbn = "i",
                authors = authors("a", "b"),
                pendingAuthorIsnis = setOf("a", "b")
            )
        assertThat(x.addAuthor(author("a")).pendingAuthorIsnis).containsExactly("b")
        assertThat(
            x.removeAuthor("b")
        ).isEqualTo(
            Publication(isbn = "i", authors = authors("a"), pendingAuthorIsnis = setOf("a"))
        )
    }

    @Test
    fun pendingReferencesMustBeReferenced() {
        assertThrows<IllegalArgumentException> {
            Publication(isbn = "i", pendingAuthorIsnis = setOf("a"))
        }
    }
}
