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
import org.tuxotpub.booksmanager.publication.domain.Author
import org.tuxotpub.booksmanager.publication.domain.Publication
import org.tuxotpub.booksmanager.publication.domain.PublicationAlreadyExistsException
import org.tuxotpub.booksmanager.publication.domain.PublicationAuthorsChanged
import org.tuxotpub.booksmanager.publication.domain.PublicationNotFoundException
import org.tuxotpub.booksmanager.publication.domain.author
import org.tuxotpub.booksmanager.publication.domain.authors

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
        Publication(id, ISBN, title, "desc", authors = authors(*authorIsnis))

    @Test
    fun save() {
        val publication = publication(null, "title", A1, A2)
        // new references await confirmation
        val pending = publication.copy(pendingAuthorIsnis = setOf(A1, A2))
        whenever(publicationRepository.save(pending)).thenReturn(pending.copy(id = 7))

        assertThat(publicationService.save(publication)).isEqualTo(pending.copy(id = 7))
        verify(
            eventPublisher
        ).publish(
            PublicationAuthorsChanged(ISBN, "title", "desc", addedAuthorIsnis = setOf(A1, A2))
        )
    }

    @Test
    fun save_rejectsAnIsbnInUse() {
        whenever(publicationRepository.existsByIsbn(ISBN)).thenReturn(true)
        assertThrows<PublicationAlreadyExistsException> {
            publicationService.save(publication(null, "t", A1))
        }
        verify(publicationRepository, never()).save(any())
    }

    @Test
    fun save_ignoresAClientId() {
        val publication = publication(99, "title", A1)
        val expected = publication.copy(id = null, pendingAuthorIsnis = setOf(A1))
        whenever(publicationRepository.save(expected)).thenReturn(expected.copy(id = 7))

        assertThat(publicationService.save(publication).id).isEqualTo(7L)
    }

    @Test
    fun update() {
        val publication = publication(
            null,
            "new",
            A2,
            A3
        ).copy(releaseDate = LocalDate.of(2020, 1, 2))
        whenever(publicationRepository.findByIsbn(ISBN)).thenReturn(publication(1, "old", A1, A2))
        // A2 stays confirmed, A3 is new
        val saved = publication.copy(id = 1, pendingAuthorIsnis = setOf(A3))
        whenever(publicationRepository.save(saved)).thenReturn(saved)

        assertThat(publicationService.update(publication)).isEqualTo(saved)
        // the details changed: author-service refreshes them on the kept reference A2 too
        verify(eventPublisher).publish(
            PublicationAuthorsChanged(
                ISBN,
                "new",
                "desc",
                LocalDate.of(2020, 1, 2),
                null,
                setOf(A3),
                setOf(A1),
                setOf(A2)
            )
        )
    }

    @Test
    fun update_keepsPendingReferencesPending() {
        val publication = publication(null, "title", A2, A3)
        whenever(publicationRepository.findByIsbn(ISBN))
            .thenReturn(publication(1, "title", A2, A3).copy(pendingAuthorIsnis = setOf(A3)))
        val saved = publication.copy(id = 1, pendingAuthorIsnis = setOf(A3))
        whenever(publicationRepository.save(saved)).thenReturn(saved)

        assertThat(publicationService.update(publication)).isEqualTo(saved)
        verifyNoInteractions(eventPublisher)
    }

    @Test
    fun update_unchangedAuthorsAndDetailsPublishesNothing() {
        val publication = publication(null, "title", A2)
        whenever(publicationRepository.findByIsbn(ISBN)).thenReturn(publication(1, "title", A2))
        whenever(
            publicationRepository.save(publication.copy(id = 1))
        ).thenReturn(publication.copy(id = 1))

        publicationService.update(publication)
        verifyNoInteractions(eventPublisher)
    }

    @Test
    fun update_changedDetailsArePublishedForTheReferences() {
        val publication = publication(null, "new", A2)
        whenever(publicationRepository.findByIsbn(ISBN)).thenReturn(publication(1, "old", A2))
        whenever(
            publicationRepository.save(publication.copy(id = 1))
        ).thenReturn(publication.copy(id = 1))

        publicationService.update(publication)
        verify(
            eventPublisher
        ).publish(PublicationAuthorsChanged(ISBN, "new", "desc", keptAuthorIsnis = setOf(A2)))
    }

    @Test
    fun update_keepsTheStoredCopyOfAKeptAuthor() {
        val publication = publication(
            null,
            "title"
        ).copy(authors = setOf(Author(A2, "client's name")))
        whenever(publicationRepository.findByIsbn(ISBN)).thenReturn(publication(1, "title", A2))
        whenever(
            publicationRepository.save(publication(1, "title", A2))
        ).thenReturn(publication(1, "title", A2))

        assertThat(publicationService.update(publication).authors).containsExactly(author(A2))
    }

    @Test
    fun update_unknownPublication() {
        whenever(publicationRepository.findByIsbn(ISBN)).thenReturn(null)
        assertThrows<PublicationNotFoundException> {
            publicationService.update(publication(null, "t", A1))
        }
        verify(publicationRepository, never()).save(any())
        verifyNoInteractions(eventPublisher)
    }

    @Test
    fun findByIsbn() {
        val publication = publication(1, "title", A1)
        whenever(publicationRepository.findByIsbn(ISBN)).thenReturn(publication)
        assertThat(publicationService.findByIsbn(ISBN)).isSameAs(publication)
    }

    @Test
    fun findByIsbn_notFound() {
        whenever(publicationRepository.findByIsbn("nope")).thenReturn(null)
        assertThrows<PublicationNotFoundException> { publicationService.findByIsbn("nope") }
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
        whenever(publicationRepository.findByIsbn(ISBN)).thenReturn(publication(1, "title", A3, A5))
        publicationService.deleteByIsbn(ISBN)
        verify(publicationRepository).deleteByIsbn(ISBN)
        verify(
            eventPublisher
        ).publish(
            PublicationAuthorsChanged(ISBN, "title", "desc", removedAuthorIsnis = setOf(A3, A5))
        )
    }

    @Test
    fun deleteByIsbn_notFound() {
        whenever(publicationRepository.findByIsbn(ISBN)).thenReturn(null)
        assertThrows<PublicationNotFoundException> { publicationService.deleteByIsbn(ISBN) }
        verify(publicationRepository, never()).deleteByIsbn(any())
    }
}
