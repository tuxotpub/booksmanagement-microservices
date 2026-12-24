package org.tuxotpub.booksmanager.publication.adapter.inbound.web

import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.tuxotpub.booksmanager.publication.domain.ReferenceStatus
import org.tuxotpub.booksmanager.publication.domain.authorOf
import org.tuxotpub.booksmanager.publication.domain.isnis
import org.tuxotpub.booksmanager.publication.domain.publicationOf

class PublicationDtoMapperTest {

    @Test
    fun toDomain_trimsTextFieldsAndReferences() {
        val dto = PublicationDto(
            isbn = " isbn1 ",
            title = " Title ",
            description = "\tDesc\n",
            releaseDate = LocalDate.of(2016, 7, 1),
            type = " Book ",
            authors = listOf(
                AuthorRefDto(" a1 ", " Name ", " Surname ", " a1@test.com "),
                AuthorRefDto(" a2", "N2", "S2", "a2@test.com", ReferenceStatus.CONFIRMED)
            )
        )

        assertThat(dto.toDomain()).usingRecursiveComparison().isEqualTo(
            publicationOf(
                isbn = "isbn1",
                title = "Title",
                description = "Desc",
                releaseDate = LocalDate.of(2016, 7, 1),
                type = "Book",
                authors = setOf(
                    authorOf("a1", "Name", "Surname", "a1@test.com"),
                    authorOf("a2", "N2", "S2", "a2@test.com")
                ),
                pendingAuthorIsnis = isnis("a1", "a2")
            )
        )
    }

    @Test
    fun toDomain_keepsMissingFieldsNull() {
        val publication = PublicationDto(isbn = "i").toDomain()

        assertThat(publication.description).isNull()
        assertThat(publication.authors).isEmpty()
    }

    @Test
    fun toDto_mapsTheAuthorsWithTheirStatus() {
        val publication =
            publicationOf(
                isbn = "i",
                authors = setOf(authorOf("a1", "N", "S", "e")),
                pendingAuthorIsnis = isnis("a1")
            )

        assertThat(
            publication.toDto().authors
        ).containsExactly(AuthorRefDto("a1", "N", "S", "e", ReferenceStatus.PENDING))
    }
}
