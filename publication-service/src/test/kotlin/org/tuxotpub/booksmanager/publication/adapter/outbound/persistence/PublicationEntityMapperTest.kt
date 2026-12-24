package org.tuxotpub.booksmanager.publication.adapter.outbound.persistence

import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.tuxotpub.booksmanager.publication.domain.ReferenceStatus
import org.tuxotpub.booksmanager.publication.domain.author
import org.tuxotpub.booksmanager.publication.domain.authorOf
import org.tuxotpub.booksmanager.publication.domain.authors
import org.tuxotpub.booksmanager.publication.domain.copy
import org.tuxotpub.booksmanager.publication.domain.isnis
import org.tuxotpub.booksmanager.publication.domain.pendingAuthorIsnis
import org.tuxotpub.booksmanager.publication.domain.publicationOf

class PublicationEntityMapperTest {

    @Test
    fun newEntityFromDomain_setsBackReferences() {
        val entity = PublicationEntity().updateFrom(
            publicationOf(isbn = "i", authors = authors("a", "b"))
        )

        val id: Long? = entity.id // BaseEntity<Long> is Java: id is a platform type, keep it boxed
        assertThat(id).isNull()
        assertThat(entity.isbn).isEqualTo("i")
        assertThat(entity.authors.map { it.authorIsni }).containsExactly("a", "b")
        assertThat(entity.authors.map { it.name }).containsExactly("name a", "name b")
        assertThat(entity.authors.map { it.surname }).containsExactly("surname a", "surname b")
        assertThat(entity.authors.map { it.email }).containsExactly("a@test.com", "b@test.com")
        entity.authors.forEach { assertThat(it.publication).isSameAs(entity) }
    }

    @Test
    fun updateFrom_mergesReferencesInPlace() {
        val entity = PublicationEntity().updateFrom(
            publicationOf(isbn = "i", title = "old", authors = authors("a", "b", "c"))
        )
        val collection = entity.authors
        val kept = entity.authors.first { it.authorIsni == "b" }

        entity.updateFrom(
            publicationOf(
                id = 1,
                isbn = "i",
                title = "new",
                releaseDate = LocalDate.of(2020, 1, 2),
                authors = linkedSetOf(authorOf("b", "renamed"), author("d"))
            )
        )

        assertThat(entity.title).isEqualTo("new")
        assertThat(entity.releaseDate).isEqualTo(LocalDate.of(2020, 1, 2))
        // managed collection instance kept (orphanRemoval)
        assertThat(entity.authors).isSameAs(collection)
        assertThat(entity.authors.map { it.authorIsni }).containsExactlyInAnyOrder("b", "d")
        assertThat(entity.authors).contains(kept) // unchanged reference row kept, not re-created
        assertThat(kept.name).isEqualTo("renamed") // details updated in place
        assertThat(kept.email).isNull()
    }

    @Test
    fun toDomain() {
        val domain =
            publicationOf(null, "i", "t", "d", LocalDate.of(2016, 7, 1), "book", authors("e", "f"))
        val entity = PublicationEntity().updateFrom(domain)
        entity.id = 3

        assertThat(entity.toDomain()).usingRecursiveComparison().isEqualTo(domain.copy(id = 3))
    }

    @Test
    fun referenceStatusIsMappedAndUpdatedInPlace() {
        val entity = PublicationEntity().updateFrom(
            publicationOf(isbn = "i", authors = authors("a", "b"), pendingAuthorIsnis = isnis("b"))
        )
        assertThat(entity.authors.associate { it.authorIsni to it.status })
            .containsEntry(
                "a",
                ReferenceStatus.CONFIRMED
            ).containsEntry("b", ReferenceStatus.PENDING)
        assertThat(entity.toDomain().pendingAuthorIsnis).containsExactly("b")

        val row = entity.authors.first { it.authorIsni == "b" }
        entity.updateFrom(publicationOf(isbn = "i", authors = authors("a", "b"))) // confirmed

        assertThat(entity.authors).contains(row) // same row, only its status changed
        assertThat(row.status).isEqualTo(ReferenceStatus.CONFIRMED)
        assertThat(entity.toDomain().pendingAuthorIsnis).isEmpty()
    }

    @Test
    fun projectionToDomain_mapsFieldsAndReferences() {
        val releaseDate = LocalDate.of(2020, 1, 2)
        val references = listOf(
            PublicationAuthorRow(
                1L,
                "0000000121000016",
                "n",
                "s",
                "e@test.com",
                ReferenceStatus.CONFIRMED
            ),
            // no copy yet
            PublicationAuthorRow(1L, "0000000121000024", null, null, null, ReferenceStatus.PENDING)
        )

        val publication = PublicationRow(
            1L,
            "isbn-1",
            "title",
            "description",
            releaseDate,
            "type"
        ).toDomain(references)

        assertThat(publication).usingRecursiveComparison().isEqualTo(
            publicationOf(
                id = 1L,
                isbn = "isbn-1",
                title = "title",
                description = "description",
                releaseDate = releaseDate,
                type = "type",
                authors = setOf(
                    authorOf("0000000121000016", "n", "s", "e@test.com"),
                    authorOf("0000000121000024")
                ),
                pendingAuthorIsnis = isnis("0000000121000024")
            )
        )
    }
}
