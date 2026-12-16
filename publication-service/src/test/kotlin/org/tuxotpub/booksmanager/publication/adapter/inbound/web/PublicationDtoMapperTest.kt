package org.tuxotpub.booksmanager.publication.adapter.inbound.web

import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.tuxotpub.booksmanager.publication.domain.Author
import org.tuxotpub.booksmanager.publication.domain.Publication
import org.tuxotpub.booksmanager.publication.domain.ReferenceStatus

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
                AuthorRefDto("a1", "Duplicate", "D", "d@test.com"),
                AuthorRefDto(" a2", "N2", "S2", "a2@test.com", ReferenceStatus.CONFIRMED)
            )
        )

        assertThat(dto.toDomain()).isEqualTo(
            Publication(
                isbn = "isbn1",
                title = "Title",
                description = "Desc",
                releaseDate = LocalDate.of(2016, 7, 1),
                type = "Book",
                authors = setOf(
                    Author("a1", "Name", "Surname", "a1@test.com"),
                    Author("a2", "N2", "S2", "a2@test.com")
                )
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
            Publication(
                isbn = "i",
                authors = setOf(Author("a1", "N", "S", "e")),
                pendingAuthorIsnis = setOf("a1")
            )

        assertThat(
            publication.toDto().authors
        ).containsExactly(AuthorRefDto("a1", "N", "S", "e", ReferenceStatus.PENDING))
    }
}
