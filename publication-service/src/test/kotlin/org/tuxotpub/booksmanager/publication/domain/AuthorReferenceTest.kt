package org.tuxotpub.booksmanager.publication.domain

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class AuthorReferenceTest {

    @Test
    fun isPendingByDefault() {
        assertThat(AuthorReference(isni = Isni("a")).isPending).isTrue()
    }

    @Test
    fun equality_isTheIsniOnly() {
        val reference = author("a")
        assertThat(authorOf("a", "other").pending())
            .isEqualTo(reference)
            .hasSameHashCodeAs(reference)
        assertThat(author("b")).isNotEqualTo(reference)
    }

    @Test
    fun hasSameStateAs_comparesEveryProperty() {
        val reference = authorOf("a", "n", "s", "e")
        assertThat(reference.hasSameStateAs(authorOf("a", "n", "s", "e"))).isTrue()
        val different = listOf(
            authorOf("x", "n", "s", "e"),
            authorOf("a", "x", "s", "e"),
            authorOf("a", "n", "x", "e"),
            authorOf("a", "n", "s", "x"),
            reference.pending(),
            reference.rejected()
        )
        assertThat(different.filter { reference.hasSameStateAs(it) }).isEmpty()
    }

    @Test
    fun withDetailsOf_keepsTheStatusAndIgnoresAnUpdateWithoutDetails() {
        val pending = author("a").pending()
        assertThat(
            pending.withDetailsOf(authorOf("a", "new"))
                .hasSameStateAs(authorOf("a", "new").pending())
        ).isTrue()
        assertThat(pending.withDetailsOf(authorOf("a"))).isSameAs(pending)
    }

    @Test
    fun keysAreNotBlankAndPrintAsThePlainKey() {
        assertThrows<IllegalArgumentException> { Isbn(" ") }
        assertThrows<IllegalArgumentException> { Isni(" ") }
        assertThat(Isbn("a")).hasToString("a").isEqualTo(Isbn("a"))
        assertThat(Isni("a")).hasToString("a").isEqualTo(Isni("a"))
    }
}
