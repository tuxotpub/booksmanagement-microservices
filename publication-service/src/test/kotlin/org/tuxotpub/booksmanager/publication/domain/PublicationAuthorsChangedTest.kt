package org.tuxotpub.booksmanager.publication.domain

import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class PublicationAuthorsChangedTest {

    private val date = LocalDate.of(2020, 1, 2)

    private fun publication(title: String, vararg isnis: String) =
        publicationOf(1, "isbn1", title, "d", date, "book", authors(*isnis))

    @Test
    fun of_isTheDiffOfTheReferencesWithThePublicationsDetails() {
        val event = PublicationAuthorsChanged.of(
            publication("t", "a", "b", "c"),
            publication("t", "b", "c", "d")
        )
        assertThat(event).isEqualTo(
            PublicationAuthorsChanged(
                Isbn("isbn1"),
                "t",
                "d",
                date,
                "book",
                isnis("d"),
                isnis("a"),
                emptySet()
            )
        )
        assertThat(event.isEmpty()).isFalse()
    }

    @Test
    fun of_createdAndDeleted() {
        assertThat(
            PublicationAuthorsChanged.of(null, publication("t", "e")).addedAuthorIsnis
        ).containsExactly(Isni("e"))
        val deleted = PublicationAuthorsChanged.of(publication("t", "e"), null)
        assertThat(deleted.removedAuthorIsnis).containsExactly(Isni("e"))
        assertThat(deleted.title).isEqualTo("t")
    }

    @Test
    fun of_unchangedIsEmpty() {
        assertThat(
            PublicationAuthorsChanged.of(
                publication("t", "a", "b"),
                publication("t", "b", "a")
            ).isEmpty()
        ).isTrue()
    }

    @Test
    fun of_changedDetailsListTheKeptReferences() {
        val event = PublicationAuthorsChanged.of(
            publication("t", "a", "b"),
            publication("renamed", "b", "c")
        )
        assertThat(event.keptAuthorIsnis).containsExactly(Isni("b"))
        assertThat(event.addedAuthorIsnis).containsExactly(Isni("c"))
        assertThat(event.title).isEqualTo("renamed")
        assertThat(event.isEmpty()).isFalse()
    }
}
