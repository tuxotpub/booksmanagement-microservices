package org.tuxotpub.booksmanager.publication.application.service

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.InjectMocks
import org.mockito.Mock
import org.mockito.junit.jupiter.MockitoExtension
import org.mockito.kotlin.any
import org.mockito.kotlin.argThat
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import org.tuxotpub.booksmanager.publication.application.port.outbound.PublicationEventPublisherPort
import org.tuxotpub.booksmanager.publication.application.port.outbound.PublicationRepositoryPort
import org.tuxotpub.booksmanager.publication.domain.AuthorPublicationsConfirmed
import org.tuxotpub.booksmanager.publication.domain.AuthorPublicationsRejected
import org.tuxotpub.booksmanager.publication.domain.Isbn
import org.tuxotpub.booksmanager.publication.domain.Isni
import org.tuxotpub.booksmanager.publication.domain.Publication
import org.tuxotpub.booksmanager.publication.domain.author
import org.tuxotpub.booksmanager.publication.domain.authorOf
import org.tuxotpub.booksmanager.publication.domain.authors
import org.tuxotpub.booksmanager.publication.domain.copy
import org.tuxotpub.booksmanager.publication.domain.publicationOf
import org.tuxotpub.booksmanager.publication.domain.sameState
import org.tuxotpub.booksmanager.publication.domain.withRejected

@ExtendWith(MockitoExtension::class)
class AuthorSyncServiceTest {

    @Mock
    private lateinit var publicationRepository: PublicationRepositoryPort

    @Mock
    private lateinit var eventPublisher: PublicationEventPublisherPort

    @InjectMocks
    private lateinit var syncService: AuthorSyncService

    /** Publication "p<n>" referencing the authors "i<n>" (ISNIs aren't validated here, the sender did that). */
    private fun publication(n: Int, vararg authors: Int) = publicationOf(
        n.toLong(),
        isbn = "p$n",
        title = "title $n",
        authors = authors(
            *authors.map {
                "i$it"
            }.toTypedArray()
        )
    )

    private fun authors(vararg n: Int) = authors(*n.map { "i$it" }.toTypedArray())

    private val i9 = author("i9")

    private fun isnis(vararg n: Int): Set<Isni> = n.mapTo(LinkedHashSet()) { Isni("i$it") }

    private fun isbns(vararg n: Int): Set<Isbn> = n.mapTo(LinkedHashSet()) { Isbn("p$it") }

    /** The confirmation of author "i9" for exactly [publication], with the publication's details. */
    private fun confirmed(publication: Publication): AuthorPublicationsConfirmed = argThat {
        authorIsni == Isni("i9") && publications.singleOrNull()?.hasSameStateAs(publication) == true
    }

    // --- participant: author-service's changes

    @Test
    fun linksAndUnlinksAndConfirmsTheAddedPublications() {
        whenever(publicationRepository.findByIsbn(Isbn("p1"))).thenReturn(publication(1, 3))
        whenever(publicationRepository.findByIsbn(Isbn("p2"))).thenReturn(publication(2, 3, 9))

        syncService.onAuthorPublicationsChanged(
            i9,
            addedIsbns = isbns(1),
            removedIsbns = isbns(2)
        )

        verify(publicationRepository).save(sameState(publication(1, 3, 9))) // linked as confirmed
        verify(publicationRepository).save(sameState(publication(2, 3)))
        // removals need no reply; the confirmed publications come with their details
        verify(eventPublisher).publish(confirmed(publication(1, 3)))
        verify(eventPublisher, never()).publish(any<AuthorPublicationsRejected>())
    }

    @Test
    fun publicationLosingItsLastAuthorIsDeleted() {
        whenever(publicationRepository.findByIsbn(Isbn("p1"))).thenReturn(publication(1, 9))
        whenever(
            publicationRepository.findByIsbn(Isbn("p2"))
        ).thenReturn(publication(2, 9).copy(pendingAuthorIsnis = isnis(9)))
        whenever(
            publicationRepository.findByIsbn(Isbn("p3"))
        ).thenReturn(publication(3, 3, 9).copy(pendingAuthorIsnis = isnis(3)))

        syncService.onAuthorPublicationsChanged(
            i9,
            addedIsbns = emptySet(),
            removedIsbns = isbns(1, 2, 3)
        )

        verify(publicationRepository).deleteByIsbn(Isbn("p1")) // sole author
        verify(publicationRepository).deleteByIsbn(Isbn("p2")) // sole (pending) author
        // another (pending) author remains
        verify(
            publicationRepository
        ).save(sameState(publication(3, 3).copy(pendingAuthorIsnis = isnis(3))))
        verify(publicationRepository, never()).deleteByIsbn(Isbn("p3"))
    }

    @Test
    fun alreadyLinkedIsConfirmedAgain() {
        whenever(publicationRepository.findByIsbn(Isbn("p1"))).thenReturn(publication(1, 9))
        whenever(publicationRepository.findByIsbn(Isbn("p2"))).thenReturn(publication(2))

        syncService.onAuthorPublicationsChanged(
            i9,
            addedIsbns = isbns(1),
            removedIsbns = isbns(2)
        )

        verify(publicationRepository, never()).save(any())
        // retry: same reply
        verify(eventPublisher).publish(confirmed(publication(1, 9)))
    }

    @Test
    fun ownPendingReferenceIsConfirmedByTheOtherSidesLink() {
        whenever(
            publicationRepository.findByIsbn(Isbn("p1"))
        ).thenReturn(publication(1, 9).copy(pendingAuthorIsnis = isnis(9)))

        syncService.onAuthorPublicationsChanged(
            i9,
            addedIsbns = isbns(1),
            removedIsbns = emptySet()
        )

        verify(publicationRepository).save(sameState(publication(1, 9)))
    }

    @Test
    fun unknownAddedPublicationsAreRejected() {
        whenever(publicationRepository.findByIsbn(Isbn("p1"))).thenReturn(publication(1))
        whenever(publicationRepository.findByIsbn(Isbn("p404"))).thenReturn(null)
        whenever(publicationRepository.findByIsbn(Isbn("p405"))).thenReturn(null)

        syncService.onAuthorPublicationsChanged(
            i9,
            addedIsbns = isbns(1, 404),
            removedIsbns = isbns(405)
        )

        // the known publication is still linked
        verify(publicationRepository).save(sameState(publication(1, 9)))
        verify(eventPublisher).publish(confirmed(publication(1)))
        // unknown removal: nothing to reject
        verify(eventPublisher).publish(AuthorPublicationsRejected(Isni("i9"), isbns(404)))
    }

    @Test
    fun keptReferencesGetTheNewDetails() {
        val renamed = authorOf("i9", "renamed")
        whenever(
            publicationRepository.findByIsbn(Isbn("p1"))
        ).thenReturn(publication(1, 3, 9).copy(pendingAuthorIsnis = isnis(9)))
        // doesn't reference i9 (any more)
        whenever(publicationRepository.findByIsbn(Isbn("p2"))).thenReturn(publication(2, 3))
        whenever(publicationRepository.findByIsbn(Isbn("p404"))).thenReturn(null)

        syncService.onAuthorPublicationsChanged(
            renamed,
            emptySet(),
            emptySet(),
            keptIsbns = isbns(1, 2, 404)
        )

        val stillPending = publication(1)
            .copy(authors = linkedSetOf(author("i3"), renamed), pendingAuthorIsnis = isnis(9))
        verify(publicationRepository).save(sameState(stillPending))
        verify(publicationRepository, never()).save(sameState(publication(2, 3)))
        verifyNoInteractions(eventPublisher) // nothing added: no reply
    }

    @Test
    fun addedAuthorReplacesTheClientsCopy() {
        whenever(publicationRepository.findByIsbn(Isbn("p1")))
            .thenReturn(
                publication(
                    1
                ).copy(
                    authors = setOf(authorOf("i9", "client's name")),
                    pendingAuthorIsnis = isnis(9)
                )
            )

        syncService.onAuthorPublicationsChanged(i9, isbns(1), emptySet())

        verify(publicationRepository).save(sameState(publication(1, 9)))
    }

    // --- originator: replies to this service's changes

    @Test
    fun confirmedAuthorsAreNoLongerPending() {
        whenever(
            publicationRepository.findByIsbn(Isbn("p1"))
        ).thenReturn(publication(1, 3, 7).copy(pendingAuthorIsnis = isnis(3, 7)))

        syncService.onPublicationAuthorsConfirmed(Isbn("p1"), authors(7, 99))

        verify(
            publicationRepository
        ).save(sameState(publication(1, 3, 7).copy(pendingAuthorIsnis = isnis(3))))
    }

    @Test
    fun confirmationIsIdempotent() {
        whenever(publicationRepository.findByIsbn(Isbn("p1"))).thenReturn(publication(1, 7))
        whenever(publicationRepository.findByIsbn(Isbn("p404"))).thenReturn(null)

        syncService.onPublicationAuthorsConfirmed(Isbn("p1"), authors(7))
        syncService.onPublicationAuthorsConfirmed(Isbn("p404"), authors(7))

        verify(publicationRepository, never()).save(any())
    }

    @Test
    fun rejectedPendingAuthorsAreCompensated() {
        whenever(publicationRepository.findByIsbn(Isbn("p1")))
            .thenReturn(publication(1, 3, 7, 8).copy(pendingAuthorIsnis = isnis(7, 8)))

        syncService.onPublicationAuthorsRejected(Isbn("p1"), isnis(7, 8, 99))

        val compensated = publication(1, 3, 7, 8).withRejected(isnis(7, 8))
        verify(publicationRepository).save(sameState(compensated))
    }

    @Test
    fun rejectedAuthorsDontKeepAPublicationThatLosesItsLastLinkedOne() {
        whenever(publicationRepository.findByIsbn(Isbn("p1")))
            .thenReturn(publication(1, 3, 9).withRejected(isnis(3)))

        syncService.onAuthorPublicationsChanged(i9, emptySet(), removedIsbns = isbns(1))

        verify(publicationRepository).deleteByIsbn(Isbn("p1"))
        verify(publicationRepository, never()).save(any())
    }

    @Test
    fun ownRejectedReferenceIsConfirmedByTheOtherSidesLink() {
        whenever(publicationRepository.findByIsbn(Isbn("p1")))
            .thenReturn(publication(1, 9).withRejected(isnis(9)))

        syncService.onAuthorPublicationsChanged(i9, isbns(1), emptySet())

        verify(publicationRepository).save(sameState(publication(1, 9)))
    }

    @Test
    fun compensationKeepsConfirmedReferencesAndIsIdempotent() {
        // 7 already confirmed
        whenever(publicationRepository.findByIsbn(Isbn("p1"))).thenReturn(publication(1, 3, 7))
        whenever(publicationRepository.findByIsbn(Isbn("p404"))).thenReturn(null)

        syncService.onPublicationAuthorsRejected(Isbn("p1"), isnis(7, 8))
        syncService.onPublicationAuthorsRejected(Isbn("p404"), isnis(7))

        verify(publicationRepository, never()).save(any())
    }
}
