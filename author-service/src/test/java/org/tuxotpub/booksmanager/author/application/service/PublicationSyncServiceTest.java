package org.tuxotpub.booksmanager.author.application.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.tuxotpub.booksmanager.author.application.port.outbound.AuthorEventPublisherPort;
import org.tuxotpub.booksmanager.author.application.port.outbound.AuthorRepositoryPort;
import org.tuxotpub.booksmanager.author.domain.Author;
import org.tuxotpub.booksmanager.author.domain.Publication;
import org.tuxotpub.booksmanager.author.domain.PublicationAuthorsConfirmed;
import org.tuxotpub.booksmanager.author.domain.PublicationAuthorsRejected;
import org.tuxotpub.booksmanager.author.domain.TestPublications;

@ExtendWith(MockitoExtension.class)
class PublicationSyncServiceTest {

    @Mock
    private AuthorRepositoryPort authorRepository;

    @Mock
    private AuthorEventPublisherPort eventPublisher;

    @InjectMocks
    private PublicationSyncService syncService;

    /** Author "i&lt;n&gt;" (ISNIs aren't validated here, the sender did that) referencing the publications "p&lt;n&gt;". */
    private static Author author(int n, int... publications) {
        return new Author((long) n, "i" + n, null, null, "a" + n + "@test.com", publications(publications));
    }

    private static Optional<Author> stored(Author author) {
        return Optional.of(author);
    }

    private static Set<String> isnis(int... n) {
        return Arrays.stream(n).mapToObj(it -> "i" + it).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static Set<String> isbns(int... n) {
        return Arrays.stream(n).mapToObj(it -> "p" + it).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static Set<Publication> publications(int... n) {
        return TestPublications.publications(isbns(n).toArray(String[]::new));
    }

    private static final Publication P9 = TestPublications.publication("p9");

    // --- participant: publication-service's changes

    @Test
    void authorLosingTheirLastPublicationIsDeleted() {
        when(authorRepository.findByIsni("i1")).thenReturn(stored(author(1, 9)));
        when(authorRepository.findByIsni("i2")).thenReturn(stored(author(2, 9).withPendingPublicationIsbns(isbns(9))));
        when(authorRepository.findByIsni("i3")).thenReturn(stored(author(3, 3, 9).withPendingPublicationIsbns(isbns(3))));

        syncService.onPublicationAuthorsChanged(P9, Set.of(), isnis(1, 2, 3), Set.of());

        verify(authorRepository).deleteByIsni("i1"); // only publication
        verify(authorRepository).deleteByIsni("i2"); // only (pending) publication
        verify(authorRepository).save(author(3, 3).withPendingPublicationIsbns(isbns(3))); // another (pending) publication remains
        verify(authorRepository, never()).deleteByIsni("i3");
        verifyNoInteractions(eventPublisher); // removals need no reply
    }

    @Test
    void linksAndUnlinksAndConfirmsTheAddedAuthors() {
        when(authorRepository.findByIsni("i1")).thenReturn(stored(author(1, 3)));
        when(authorRepository.findByIsni("i2")).thenReturn(stored(author(2, 3, 9)));

        syncService.onPublicationAuthorsChanged(P9, isnis(1), isnis(2), Set.of());

        verify(authorRepository).save(author(1, 3, 9)); // linked as confirmed, with the publication's details
        verify(authorRepository).save(author(2, 3));
        verify(eventPublisher).publish(new PublicationAuthorsConfirmed("p9", Set.of(author(1, 3)))); // with the author's details
        verifyNoMoreInteractions(eventPublisher); // removals need no reply
    }

    @Test
    void alreadyLinkedIsConfirmedAgain() {
        when(authorRepository.findByIsni("i1")).thenReturn(stored(author(1, 9)));
        when(authorRepository.findByIsni("i2")).thenReturn(stored(author(2)));

        syncService.onPublicationAuthorsChanged(P9, isnis(1), isnis(2), Set.of());

        verify(authorRepository, never()).save(any());
        verify(eventPublisher).publish(new PublicationAuthorsConfirmed("p9", Set.of(author(1, 9)))); // redelivery: same reply
    }

    @Test
    void ownPendingReferenceIsConfirmedByTheOtherSidesLink() {
        when(authorRepository.findByIsni("i1")).thenReturn(stored(author(1, 9).withPendingPublicationIsbns(isbns(9))));

        syncService.onPublicationAuthorsChanged(P9, isnis(1), Set.of(), Set.of());

        verify(authorRepository).save(author(1, 9));
    }

    @Test
    void unknownAddedAuthorsAreRejected() {
        when(authorRepository.findByIsni("i1")).thenReturn(stored(author(1)));
        when(authorRepository.findByIsni("i404")).thenReturn(Optional.empty());
        when(authorRepository.findByIsni("i405")).thenReturn(Optional.empty());

        syncService.onPublicationAuthorsChanged(P9, isnis(1, 404), isnis(405), Set.of());

        verify(authorRepository).save(author(1, 9)); // the known author is still linked
        verify(eventPublisher).publish(new PublicationAuthorsConfirmed("p9", Set.of(author(1))));
        verify(eventPublisher).publish(new PublicationAuthorsRejected("p9", isnis(404))); // unknown removal: nothing to reject
    }

    @Test
    void keptReferencesGetTheNewDetails() {
        Publication renamed = new Publication("p9", "renamed", null, null, null);
        when(authorRepository.findByIsni("i1")).thenReturn(stored(author(1, 3, 9).withPendingPublicationIsbns(isbns(9))));
        when(authorRepository.findByIsni("i2")).thenReturn(stored(author(2, 3))); // doesn't reference p9 (any more)
        when(authorRepository.findByIsni("i404")).thenReturn(Optional.empty());

        syncService.onPublicationAuthorsChanged(renamed, Set.of(), Set.of(), isnis(1, 2, 404));

        Author expected = new Author(1L, "i1", null, null, "a1@test.com",
                new LinkedHashSet<>(List.of(TestPublications.publication("p3"), renamed)), isbns(9));
        verify(authorRepository).save(expected); // still pending
        verifyNoMoreInteractions(eventPublisher);
        verify(authorRepository, never()).save(author(2, 3));
    }

    @Test
    void addedPublicationReplacesTheClientsCopy() {
        Publication clientCopy = new Publication("p9", "client's title", null, null, null);
        when(authorRepository.findByIsni("i1")).thenReturn(stored(
                new Author(1L, "i1", null, null, "a1@test.com", Set.of(clientCopy), Set.of("p9"))));

        syncService.onPublicationAuthorsChanged(P9, isnis(1), Set.of(), Set.of());

        verify(authorRepository).save(author(1, 9));
    }

    // --- originator: replies to this service's changes

    @Test
    void confirmedPublicationsAreNoLongerPending() {
        when(authorRepository.findByIsni("i1")).thenReturn(stored(author(1, 3, 7).withPendingPublicationIsbns(isbns(3, 7))));

        syncService.onAuthorPublicationsConfirmed("i1", publications(7, 99));

        verify(authorRepository).save(author(1, 3, 7).withPendingPublicationIsbns(isbns(3)));
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void confirmationIsIdempotent() {
        when(authorRepository.findByIsni("i1")).thenReturn(stored(author(1, 7)));
        when(authorRepository.findByIsni("i404")).thenReturn(Optional.empty());

        syncService.onAuthorPublicationsConfirmed("i1", publications(7));
        syncService.onAuthorPublicationsConfirmed("i404", publications(7));

        verify(authorRepository, never()).save(any());
    }

    @Test
    void rejectedPendingPublicationsAreCompensated() {
        when(authorRepository.findByIsni("i1")).thenReturn(stored(author(1, 3, 7, 8).withPendingPublicationIsbns(isbns(7, 8))));

        syncService.onAuthorPublicationsRejected("i1", isbns(7, 8, 99));

        verify(authorRepository).save(author(1, 3));
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void compensationKeepsConfirmedReferencesAndIsIdempotent() {
        when(authorRepository.findByIsni("i1")).thenReturn(stored(author(1, 3, 7))); // 7 already confirmed
        when(authorRepository.findByIsni("i404")).thenReturn(Optional.empty());

        syncService.onAuthorPublicationsRejected("i1", isbns(7, 8));
        syncService.onAuthorPublicationsRejected("i404", isbns(7));

        verify(authorRepository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }
}
