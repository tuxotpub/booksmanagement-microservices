package org.tuxotpub.booksmanager.author.application.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.tuxotpub.booksmanager.author.domain.TestAuthors.sameState;
import static org.tuxotpub.booksmanager.author.domain.TestAuthors.withPending;
import static org.tuxotpub.booksmanager.author.domain.TestAuthors.withRejected;
import static org.tuxotpub.booksmanager.author.domain.TestPublications.publication;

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
import org.tuxotpub.booksmanager.author.domain.Isbn;
import org.tuxotpub.booksmanager.author.domain.Isni;
import org.tuxotpub.booksmanager.author.domain.PublicationAuthorsConfirmed;
import org.tuxotpub.booksmanager.author.domain.PublicationAuthorsRejected;
import org.tuxotpub.booksmanager.author.domain.PublicationReference;
import org.tuxotpub.booksmanager.author.domain.TestPublications;

@ExtendWith(MockitoExtension.class)
class PublicationSyncServiceTest {

  @Mock private AuthorRepositoryPort authorRepository;

  @Mock private AuthorEventPublisherPort eventPublisher;

  @InjectMocks private PublicationSyncService syncService;

  /**
   * Author "i&lt;n&gt;" (ISNIs aren't validated here, the sender did that) referencing the
   * publications "p&lt;n&gt;".
   */
  private static Author author(int n, int... publications) {
    return Author.builder()
        .id((long) n)
        .isni(new Isni("i" + n))
        .email("a" + n + "@test.com")
        .publications(publications(publications))
        .build();
  }

  private static Optional<Author> stored(Author author) {
    return Optional.of(author);
  }

  private static Set<Isni> isnis(int... n) {
    return Arrays.stream(n)
        .mapToObj(it -> new Isni("i" + it))
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  private static Set<Isbn> isbns(int... n) {
    return Arrays.stream(n)
        .mapToObj(it -> new Isbn("p" + it))
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  private static Set<PublicationReference> publications(int... n) {
    return TestPublications.publications(
        Arrays.stream(n).mapToObj(it -> "p" + it).toArray(String[]::new));
  }

  private static final PublicationReference P9 = publication("p9");

  /** The confirmation of publication "p9" for exactly {@code author}, with the author's details. */
  private static PublicationAuthorsConfirmed confirmed(Author author) {
    return argThat(
        (PublicationAuthorsConfirmed event) ->
            event != null
                && event.publicationIsbn().equals(new Isbn("p9"))
                && event.authors().size() == 1
                && event.authors().iterator().next().hasSameStateAs(author));
  }

  // --- participant: publication-service's changes

  @Test
  void authorLosingTheirLastPublicationIsDeleted() {
    when(authorRepository.findByIsni(new Isni("i1"))).thenReturn(stored(author(1, 9)));
    when(authorRepository.findByIsni(new Isni("i2")))
        .thenReturn(stored(withPending(author(2, 9), "p9")));
    when(authorRepository.findByIsni(new Isni("i3")))
        .thenReturn(stored(withPending(author(3, 3, 9), "p3")));

    syncService.onPublicationAuthorsChanged(P9, Set.of(), isnis(1, 2, 3), Set.of());

    verify(authorRepository).deleteByIsni(new Isni("i1")); // only publication
    verify(authorRepository).deleteByIsni(new Isni("i2")); // only (pending) publication
    // another (pending) publication remains
    verify(authorRepository).save(sameState(withPending(author(3, 3), "p3")));
    verify(authorRepository, never()).deleteByIsni(new Isni("i3"));
    verifyNoInteractions(eventPublisher); // removals need no reply
  }

  @Test
  void linksAndUnlinksAndConfirmsTheAddedAuthors() {
    when(authorRepository.findByIsni(new Isni("i1"))).thenReturn(stored(author(1, 3)));
    when(authorRepository.findByIsni(new Isni("i2"))).thenReturn(stored(author(2, 3, 9)));

    syncService.onPublicationAuthorsChanged(P9, isnis(1), isnis(2), Set.of());

    // linked as confirmed, with the publication's details
    verify(authorRepository).save(sameState(author(1, 3, 9)));
    verify(authorRepository).save(sameState(author(2, 3)));
    verify(eventPublisher)
        .publish(confirmed(author(1, 3))); // with the author's details
    verifyNoMoreInteractions(eventPublisher); // removals need no reply
  }

  @Test
  void alreadyLinkedIsConfirmedAgain() {
    when(authorRepository.findByIsni(new Isni("i1"))).thenReturn(stored(author(1, 9)));
    when(authorRepository.findByIsni(new Isni("i2"))).thenReturn(stored(author(2)));

    syncService.onPublicationAuthorsChanged(P9, isnis(1), isnis(2), Set.of());

    verify(authorRepository, never()).save(any());
    verify(eventPublisher)
        .publish(confirmed(author(1, 9))); // redelivery: same reply
  }

  @Test
  void ownPendingReferenceIsConfirmedByTheOtherSidesLink() {
    when(authorRepository.findByIsni(new Isni("i1")))
        .thenReturn(stored(withPending(author(1, 9), "p9")));

    syncService.onPublicationAuthorsChanged(P9, isnis(1), Set.of(), Set.of());

    verify(authorRepository).save(sameState(author(1, 9)));
  }

  @Test
  void unknownAddedAuthorsAreRejected() {
    when(authorRepository.findByIsni(new Isni("i1"))).thenReturn(stored(author(1)));
    when(authorRepository.findByIsni(new Isni("i404"))).thenReturn(Optional.empty());
    when(authorRepository.findByIsni(new Isni("i405"))).thenReturn(Optional.empty());

    syncService.onPublicationAuthorsChanged(P9, isnis(1, 404), isnis(405), Set.of());

    verify(authorRepository).save(sameState(author(1, 9))); // the known author is still linked
    verify(eventPublisher).publish(confirmed(author(1)));
    // unknown removal: nothing to reject
    verify(eventPublisher).publish(new PublicationAuthorsRejected(new Isbn("p9"), isnis(404)));
  }

  @Test
  void keptReferencesGetTheNewDetails() {
    final PublicationReference renamed = publication("p9", "renamed");
    when(authorRepository.findByIsni(new Isni("i1")))
        .thenReturn(stored(withPending(author(1, 3, 9), "p9")));
    when(authorRepository.findByIsni(new Isni("i2")))
        .thenReturn(stored(author(2, 3))); // doesn't reference p9 (any more)
    when(authorRepository.findByIsni(new Isni("i404"))).thenReturn(Optional.empty());

    syncService.onPublicationAuthorsChanged(renamed, Set.of(), Set.of(), isnis(1, 2, 404));

    Author expected =
        Author.builder()
            .id(1L)
            .isni(new Isni("i1"))
            .email("a1@test.com")
            .publications(new LinkedHashSet<>(List.of(publication("p3"), renamed.pending())))
            .build();
    verify(authorRepository).save(sameState(expected)); // still pending
    verifyNoMoreInteractions(eventPublisher);
    verify(authorRepository, never()).save(sameState(author(2, 3)));
  }

  @Test
  void addedPublicationReplacesTheClientsCopy() {
    PublicationReference clientCopy = publication("p9", "client's title");
    when(authorRepository.findByIsni(new Isni("i1")))
        .thenReturn(
            stored(
                Author.builder()
                    .id(1L)
                    .isni(new Isni("i1"))
                    .email("a1@test.com")
                    .publications(Set.of(clientCopy.pending()))
                    .build()));

    syncService.onPublicationAuthorsChanged(P9, isnis(1), Set.of(), Set.of());

    verify(authorRepository).save(sameState(author(1, 9)));
  }

  // --- originator: replies to this service's changes

  @Test
  void confirmedPublicationsAreNoLongerPending() {
    when(authorRepository.findByIsni(new Isni("i1")))
        .thenReturn(stored(withPending(author(1, 3, 7), "p3", "p7")));

    syncService.onAuthorPublicationsConfirmed(new Isni("i1"), publications(7, 99));

    verify(authorRepository).save(sameState(withPending(author(1, 3, 7), "p3")));
    verifyNoInteractions(eventPublisher);
  }

  @Test
  void confirmationIsIdempotent() {
    when(authorRepository.findByIsni(new Isni("i1"))).thenReturn(stored(author(1, 7)));
    when(authorRepository.findByIsni(new Isni("i404"))).thenReturn(Optional.empty());

    syncService.onAuthorPublicationsConfirmed(new Isni("i1"), publications(7));
    syncService.onAuthorPublicationsConfirmed(new Isni("i404"), publications(7));

    verify(authorRepository, never()).save(any());
  }

  @Test
  void rejectedPendingPublicationsAreCompensated() {
    when(authorRepository.findByIsni(new Isni("i1")))
        .thenReturn(stored(withPending(author(1, 3, 7, 8), "p7", "p8")));

    syncService.onAuthorPublicationsRejected(new Isni("i1"), isbns(7, 8, 99));

    verify(authorRepository).save(sameState(withRejected(author(1, 3, 7, 8), "p7", "p8")));
    verifyNoInteractions(eventPublisher);
  }

  @Test
  void rejectedPublicationsDontKeepAnAuthorWhoLosesTheirLastLinkedOne() {
    when(authorRepository.findByIsni(new Isni("i1")))
        .thenReturn(stored(withRejected(author(1, 3, 9), "p3")));

    syncService.onPublicationAuthorsChanged(P9, Set.of(), isnis(1), Set.of());

    verify(authorRepository).deleteByIsni(new Isni("i1"));
    verify(authorRepository, never()).save(any());
  }

  @Test
  void ownRejectedReferenceIsConfirmedByTheOtherSidesLink() {
    when(authorRepository.findByIsni(new Isni("i1")))
        .thenReturn(stored(withRejected(author(1, 9), "p9")));

    syncService.onPublicationAuthorsChanged(P9, isnis(1), Set.of(), Set.of());

    verify(authorRepository).save(sameState(author(1, 9)));
  }

  @Test
  void compensationKeepsConfirmedReferencesAndIsIdempotent() {
    when(authorRepository.findByIsni(new Isni("i1")))
        .thenReturn(stored(author(1, 3, 7))); // 7 already confirmed
    when(authorRepository.findByIsni(new Isni("i404"))).thenReturn(Optional.empty());

    syncService.onAuthorPublicationsRejected(new Isni("i1"), isbns(7, 8));
    syncService.onAuthorPublicationsRejected(new Isni("i404"), isbns(7));

    verify(authorRepository, never()).save(any());
    verifyNoInteractions(eventPublisher);
  }
}
