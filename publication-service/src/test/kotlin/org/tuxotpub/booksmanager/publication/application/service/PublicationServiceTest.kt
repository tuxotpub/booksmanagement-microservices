package org.tuxotpub.booksmanager.publication.application.service

import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.InjectMocks
import org.mockito.Mock
import org.mockito.junit.jupiter.MockitoExtension
import org.mockito.kotlin.any
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import org.tuxotpub.booksmanager.common.paging.PageQuery
import org.tuxotpub.booksmanager.common.paging.PageResult
import org.tuxotpub.booksmanager.publication.application.port.outbound.PublicationEventPublisherPort
import org.tuxotpub.booksmanager.publication.application.port.outbound.PublicationRepositoryPort
import org.tuxotpub.booksmanager.publication.domain.Isbn
import org.tuxotpub.booksmanager.publication.domain.PublicationAlreadyExistsException
import org.tuxotpub.booksmanager.publication.domain.PublicationAuthorsChanged
import org.tuxotpub.booksmanager.publication.domain.PublicationNotFoundException
import org.tuxotpub.booksmanager.publication.domain.author
import org.tuxotpub.booksmanager.publication.domain.authorOf
import org.tuxotpub.booksmanager.publication.domain.authors
import org.tuxotpub.booksmanager.publication.domain.copy
import org.tuxotpub.booksmanager.publication.domain.isnis
import org.tuxotpub.booksmanager.publication.domain.publicationOf
import org.tuxotpub.booksmanager.publication.domain.sameState

@ExtendWith(MockitoExtension::class)
class PublicationServiceTest {

    @Mock
    private lateinit var publicationRepository: PublicationRepositoryPort

    @Mock
    private lateinit var eventPublisher: PublicationEventPublisherPort

    @InjectMocks
    private lateinit var publicationService: PublicationService

    private companion object {
        const val A1 = "0000000121000016"
        const val A2 = "0000000121000024"
        const val A3 = "0000000121000032"
        const val A5 = "0000000121000059"
        const val ISBN = "isbn-x"
    }

    /** As stored ([id] set) or as sent by a client ([id] null). */
    private fun publication(id: Long?, title: String, vararg authorIsnis: String) =
        publicationOf(id, ISBN, title, "desc", authors = authors(*authorIsnis))

    @Test
    fun save() {
        // as the web adapter passes it: no id, all references pending
        val publication =
            publication(null, "title", A1, A2).copy(pendingAuthorIsnis = isnis(A1, A2))
        whenever(publicationRepository.findByIsbn(Isbn(ISBN))).thenReturn(null)
        whenever(publicationRepository.save(sameState(publication)))
            .thenReturn(publication.copy(id = 7))

        assertThat(
            publicationService.save(publication)
        ).usingRecursiveComparison().isEqualTo(publication.copy(id = 7))
        verify(
            eventPublisher
        ).publish(
            PublicationAuthorsChanged(Isbn(ISBN), "title", "desc", addedAuthorIsnis = isnis(A1, A2))
        )
    }

    @Test
    fun save_rejectsAnIsbnInUse() {
        val publication = publication(null, "t", A1)
        whenever(publicationRepository.findByIsbn(Isbn(ISBN)))
            .thenReturn(publication.copy(id = 1))
        assertThrows<PublicationAlreadyExistsException> { publicationService.save(publication) }
        verify(publicationRepository, never()).save(any())
        verifyNoInteractions(eventPublisher)
    }

    @Test
    fun update() {
        val publication = publication(
            null,
            "new",
            A2,
            A3
        ).copy(releaseDate = LocalDate.of(2020, 1, 2))
        whenever(
            publicationRepository.findByIsbn(Isbn(ISBN))
        ).thenReturn(publication(1, "old", A1, A2))
        // A2 stays confirmed, A3 is new
        val saved = publication.copy(id = 1, pendingAuthorIsnis = isnis(A3))
        whenever(publicationRepository.save(sameState(saved))).thenReturn(saved)

        assertThat(
            publicationService.update(publication)
        ).usingRecursiveComparison().isEqualTo(saved)
        // the details changed: author-service refreshes them on the kept reference A2 too
        verify(eventPublisher).publish(
            PublicationAuthorsChanged(
                Isbn(ISBN),
                "new",
                "desc",
                LocalDate.of(2020, 1, 2),
                null,
                isnis(A3),
                isnis(A1),
                isnis(A2)
            )
        )
    }

    @Test
    fun update_keepsPendingReferencesPending() {
        val publication = publication(null, "title", A2, A3)
        whenever(publicationRepository.findByIsbn(Isbn(ISBN)))
            .thenReturn(publication(1, "title", A2, A3).copy(pendingAuthorIsnis = isnis(A3)))
        val saved = publication.copy(id = 1, pendingAuthorIsnis = isnis(A3))
        whenever(publicationRepository.save(sameState(saved))).thenReturn(saved)

        assertThat(
            publicationService.update(publication)
        ).usingRecursiveComparison().isEqualTo(saved)
        verifyNoInteractions(eventPublisher)
    }

    @Test
    fun update_unchangedAuthorsAndDetailsPublishesNothing() {
        val publication = publication(null, "title", A2)
        whenever(
            publicationRepository.findByIsbn(Isbn(ISBN))
        ).thenReturn(publication(1, "title", A2))
        whenever(
            publicationRepository.save(sameState(publication.copy(id = 1)))
        ).thenReturn(publication.copy(id = 1))

        publicationService.update(publication)
        verifyNoInteractions(eventPublisher)
    }

    @Test
    fun update_changedDetailsArePublishedForTheReferences() {
        val publication = publication(null, "new", A2)
        whenever(publicationRepository.findByIsbn(Isbn(ISBN))).thenReturn(publication(1, "old", A2))
        whenever(
            publicationRepository.save(sameState(publication.copy(id = 1)))
        ).thenReturn(publication.copy(id = 1))

        publicationService.update(publication)
        verify(
            eventPublisher
        ).publish(PublicationAuthorsChanged(Isbn(ISBN), "new", "desc", keptAuthorIsnis = isnis(A2)))
    }

    @Test
    fun update_keepsTheStoredCopyOfKeptAuthor() {
        val publication = publication(
            null,
            "title"
        ).copy(authors = setOf(authorOf(A2, "client's name")))
        whenever(
            publicationRepository.findByIsbn(Isbn(ISBN))
        ).thenReturn(publication(1, "title", A2))
        whenever(
            publicationRepository.save(sameState(publication(1, "title", A2)))
        ).thenReturn(publication(1, "title", A2))

        assertThat(publicationService.update(publication).authors)
            .usingRecursiveFieldByFieldElementComparator()
            .containsExactly(author(A2))
    }

    @Test
    fun update_unknownPublication() {
        whenever(publicationRepository.findByIsbn(Isbn(ISBN))).thenReturn(null)
        assertThrows<PublicationNotFoundException> {
            publicationService.update(publication(null, "t", A1))
        }
        verify(publicationRepository, never()).save(any())
        verifyNoInteractions(eventPublisher)
    }

    @Test
    fun findByIsbn() {
        val publication = publication(1, "title", A1)
        whenever(publicationRepository.findByIsbn(Isbn(ISBN))).thenReturn(publication)
        assertThat(publicationService.findByIsbn(Isbn(ISBN))).isSameAs(publication)
    }

    @Test
    fun findByIsbn_notFound() {
        whenever(publicationRepository.findByIsbn(Isbn("nope"))).thenReturn(null)
        assertThrows<PublicationNotFoundException> { publicationService.findByIsbn(Isbn("nope")) }
    }

    @Test
    fun findAll() {
        val query = PageQuery(1, 10)
        val publications = PageResult(listOf(publication(1, "title")), 11)
        whenever(publicationRepository.findAll(query)).thenReturn(publications)
        assertThat(publicationService.findAll(query)).isEqualTo(publications)
    }

    @Test
    fun deleteByIsbn() {
        whenever(
            publicationRepository.findByIsbn(Isbn(ISBN))
        ).thenReturn(publication(1, "title", A3, A5))
        publicationService.deleteByIsbn(Isbn(ISBN))
        verify(publicationRepository).deleteByIsbn(Isbn(ISBN))
        verify(
            eventPublisher
        ).publish(
            PublicationAuthorsChanged(
                Isbn(ISBN),
                "title",
                "desc",
                removedAuthorIsnis = isnis(A3, A5)
            )
        )
    }

    @Test
    fun deleteByIsbn_notFound() {
        whenever(publicationRepository.findByIsbn(Isbn(ISBN))).thenReturn(null)
        assertThrows<PublicationNotFoundException> { publicationService.deleteByIsbn(Isbn(ISBN)) }
        verify(publicationRepository, never()).deleteByIsbn(any())
    }
}
