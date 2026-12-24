package org.tuxotpub.booksmanager.author.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.tuxotpub.booksmanager.author.domain.TestAuthors.sameState;
import static org.tuxotpub.booksmanager.author.domain.TestAuthors.withPending;
import static org.tuxotpub.booksmanager.author.domain.TestPublications.isbns;
import static org.tuxotpub.booksmanager.author.domain.TestPublications.publication;
import static org.tuxotpub.booksmanager.author.domain.TestPublications.publications;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.tuxotpub.booksmanager.author.application.port.outbound.AuthorEventPublisherPort;
import org.tuxotpub.booksmanager.author.application.port.outbound.AuthorRepositoryPort;
import org.tuxotpub.booksmanager.author.domain.Author;
import org.tuxotpub.booksmanager.author.domain.AuthorAlreadyExistsException;
import org.tuxotpub.booksmanager.author.domain.AuthorNotFoundException;
import org.tuxotpub.booksmanager.author.domain.AuthorPublicationsChanged;
import org.tuxotpub.booksmanager.author.domain.Isbn;
import org.tuxotpub.booksmanager.author.domain.Isni;
import org.tuxotpub.booksmanager.common.paging.PageQuery;
import org.tuxotpub.booksmanager.common.paging.PageResult;

@ExtendWith(MockitoExtension.class)
class AuthorServiceTest {

  private static final Isni ISNI = new Isni("0000000121000016");

  @Mock private AuthorRepositoryPort authorRepository;

  @Mock private AuthorEventPublisherPort eventPublisher;

  @InjectMocks private AuthorService authorService;

  /** As stored ({@code id} set) or as sent by a client ({@code id} null), with {@link #ISNI}. */
  private static Author author(Long id, String email, String... isbns) {
    return Author.builder()
        .id(id)
        .isni(ISNI)
        .name("name")
        .surname("surname")
        .email(email)
        .publications(publications(isbns))
        .build();
  }

  private static AuthorPublicationsChanged changed(
      String email, Set<Isbn> added, Set<Isbn> removed, Set<Isbn> kept) {
    return new AuthorPublicationsChanged(ISNI, "name", "surname", email, added, removed, kept);
  }

  @Test
  void save() {
    // as the web adapter passes it: no id, all references pending
    Author author = withPending(author(null, "a@test.com", "a", "b"), "a", "b");
    when(authorRepository.findByIsni(ISNI)).thenReturn(Optional.empty());
    when(authorRepository.save(sameState(author))).thenReturn(author.withId(7L));

    assertThat(authorService.save(author))
        .usingRecursiveComparison()
        .isEqualTo(author.withId(7L));
    verify(eventPublisher).publish(changed("a@test.com", isbns("a", "b"), Set.of(), Set.of()));
  }

  @Test
  void save_rejectsAnIsniInUse() {
    Author author = author(null, "a@test.com", "a");
    when(authorRepository.findByIsni(ISNI)).thenReturn(Optional.of(author.withId(1L)));
    assertThrows(AuthorAlreadyExistsException.class, () -> authorService.save(author));
    verify(authorRepository, never()).save(any());
    verifyNoInteractions(eventPublisher);
  }

  @Test
  void update() {
    Author author = author(null, "new@test.com", "b", "d");
    when(authorRepository.findByIsni(ISNI))
        .thenReturn(Optional.of(author(1L, "old@test.com", "a", "b")));
    Author saved =
        withPending(author.withId(1L), "d"); // b stays confirmed, d is new
    when(authorRepository.save(sameState(saved))).thenReturn(saved);

    assertThat(authorService.update(author))
        .usingRecursiveComparison()
        .isEqualTo(saved);
    // the email changed: publication-service refreshes it on the kept reference b too
    verify(eventPublisher).publish(changed("new@test.com", isbns("d"), isbns("a"), isbns("b")));
  }

  @Test
  void update_keepsPendingReferencesPending() {
    Author author = author(null, "a@test.com", "b", "c");
    when(authorRepository.findByIsni(ISNI))
        .thenReturn(
            Optional.of(
                withPending(author(1L, "a@test.com", "b", "c"), "c")));
    Author saved = withPending(author.withId(1L), "c");
    when(authorRepository.save(sameState(saved))).thenReturn(saved);

    assertThat(authorService.update(author))
        .usingRecursiveComparison()
        .isEqualTo(saved);
    verifyNoInteractions(eventPublisher);
  }

  @Test
  void update_unchangedPublicationsAndDetailsPublishesNothing() {
    Author author = author(null, "a@test.com", "b");
    when(authorRepository.findByIsni(ISNI)).thenReturn(Optional.of(author(1L, "a@test.com", "b")));
    when(authorRepository.save(sameState(author.withId(1L)))).thenReturn(author.withId(1L));

    authorService.update(author);
    verifyNoInteractions(eventPublisher);
  }

  @Test
  void update_changedDetailsArePublishedForTheReferences() {
    Author author = author(null, "new@test.com", "b");
    when(authorRepository.findByIsni(ISNI))
        .thenReturn(Optional.of(author(1L, "old@test.com", "b")));
    when(authorRepository.save(sameState(author.withId(1L)))).thenReturn(author.withId(1L));

    authorService.update(author);
    verify(eventPublisher).publish(changed("new@test.com", Set.of(), Set.of(), isbns("b")));
  }

  @Test
  void update_keepsTheStoredCopyOfKeptPublication() {
    Author author =
        Author.builder()
            .isni(ISNI)
            .name("name")
            .surname("surname")
            .email("a@test.com")
            .publications(Set.of(publication("b", "client's title")))
            .build();
    when(authorRepository.findByIsni(ISNI)).thenReturn(Optional.of(author(1L, "a@test.com", "b")));
    when(authorRepository.save(sameState(author(1L, "a@test.com", "b"))))
        .thenReturn(author(1L, "a@test.com", "b"));

    assertThat(authorService.update(author).publications())
        .usingRecursiveFieldByFieldElementComparator()
        .containsExactly(publication("b"));
  }

  @Test
  void update_unknownAuthor() {
    when(authorRepository.findByIsni(ISNI)).thenReturn(Optional.empty());
    assertThrows(
        AuthorNotFoundException.class, () -> authorService.update(author(null, "x@test.com", "a")));
    verify(authorRepository, never()).save(any());
    verifyNoInteractions(eventPublisher);
  }

  @Test
  void findByIsni_notFound() {
    when(authorRepository.findByIsni(ISNI)).thenReturn(Optional.empty());
    assertThrows(AuthorNotFoundException.class, () -> authorService.findByIsni(ISNI));
  }

  @Test
  void findByEmail_notFound() {
    when(authorRepository.findByEmail("x@test.com")).thenReturn(Optional.empty());
    assertThrows(AuthorNotFoundException.class, () -> authorService.findByEmail("x@test.com"));
  }

  @Test
  void findAll() {
    PageQuery query = new PageQuery(1, 10);
    PageResult<Author> authors = new PageResult<>(List.of(author(1L, "a@test.com")), 11);
    when(authorRepository.findAll(query)).thenReturn(authors);
    assertThat(authorService.findAll(query)).isEqualTo(authors);
  }

  @Test
  void deleteByIsni() {
    when(authorRepository.findByIsni(ISNI))
        .thenReturn(Optional.of(author(1L, "a@test.com", "c", "e")));
    authorService.deleteByIsni(ISNI);
    verify(authorRepository).deleteByIsni(ISNI);
    verify(eventPublisher).publish(changed("a@test.com", Set.of(), isbns("c", "e"), Set.of()));
  }

  @Test
  void deleteByIsni_notFound() {
    when(authorRepository.findByIsni(ISNI)).thenReturn(Optional.empty());
    assertThrows(AuthorNotFoundException.class, () -> authorService.deleteByIsni(ISNI));
    verify(authorRepository, never()).deleteByIsni(any());
  }
}
