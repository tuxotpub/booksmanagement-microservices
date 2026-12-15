package org.tuxotpub.booksmanager.author.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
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
import org.tuxotpub.booksmanager.author.domain.Publication;
import org.tuxotpub.booksmanager.common.paging.PageQuery;
import org.tuxotpub.booksmanager.common.paging.PageResult;

@ExtendWith(MockitoExtension.class)
class AuthorServiceTest {

    private static final String ISNI = "0000000121000016";

    @Mock
    private AuthorRepositoryPort authorRepository;

    @Mock
    private AuthorEventPublisherPort eventPublisher;

    @InjectMocks
    private AuthorService authorService;

    /** As stored ({@code id} set) or as sent by a client ({@code id} null), with {@link #ISNI}. */
    private static Author author(Long id, String email, String... isbns) {
        return new Author(id, ISNI, "name", "surname", email, publications(isbns));
    }

    private static AuthorPublicationsChanged changed(String email, Set<String> added, Set<String> removed, Set<String> kept) {
        return new AuthorPublicationsChanged(ISNI, "name", "surname", email, added, removed, kept);
    }

    @Test
    void save() {
        Author author = author(null, "a@test.com", "a", "b");
        Author pending = author.withPendingPublicationIsbns(Set.of("a", "b")); // new references await confirmation
        when(authorRepository.save(pending)).thenReturn(pending.withId(7L));

        assertThat(authorService.save(author)).isEqualTo(pending.withId(7L));
        verify(eventPublisher).publish(changed("a@test.com", Set.of("a", "b"), Set.of(), Set.of()));
    }

    @Test
    void save_rejectsAnIsniInUse() {
        when(authorRepository.existsByIsni(ISNI)).thenReturn(true);
        assertThrows(AuthorAlreadyExistsException.class, () -> authorService.save(author(null, "a@test.com", "a")));
        verify(authorRepository, never()).save(any());
    }

    @Test
    void save_ignoresAClientId() {
        Author author = author(99L, "e@mail", "a");
        Author expected = author.withId(null).withPendingPublicationIsbns(Set.of("a"));
        when(authorRepository.save(expected)).thenReturn(expected.withId(7L));

        assertThat(authorService.save(author).id()).isEqualTo(7L);
    }

    @Test
    void update() {
        Author author = author(null, "new@test.com", "b", "d");
        when(authorRepository.findByIsni(ISNI)).thenReturn(Optional.of(author(1L, "old@test.com", "a", "b")));
        Author saved = author.withId(1L).withPendingPublicationIsbns(Set.of("d")); // b stays confirmed, d is new
        when(authorRepository.save(saved)).thenReturn(saved);

        assertThat(authorService.update(author)).isEqualTo(saved);
        // the email changed: publication-service refreshes it on the kept reference b too
        verify(eventPublisher).publish(changed("new@test.com", Set.of("d"), Set.of("a"), Set.of("b")));
    }

    @Test
    void update_keepsPendingReferencesPending() {
        Author author = author(null, "a@test.com", "b", "c");
        when(authorRepository.findByIsni(ISNI))
                .thenReturn(Optional.of(author(1L, "a@test.com", "b", "c").withPendingPublicationIsbns(Set.of("c"))));
        Author saved = author.withId(1L).withPendingPublicationIsbns(Set.of("c"));
        when(authorRepository.save(saved)).thenReturn(saved);

        assertThat(authorService.update(author)).isEqualTo(saved);
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void update_unchangedPublicationsAndDetailsPublishesNothing() {
        Author author = author(null, "a@test.com", "b");
        when(authorRepository.findByIsni(ISNI)).thenReturn(Optional.of(author(1L, "a@test.com", "b")));
        when(authorRepository.save(author.withId(1L))).thenReturn(author.withId(1L));

        authorService.update(author);
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void update_changedDetailsArePublishedForTheReferences() {
        Author author = author(null, "new@test.com", "b");
        when(authorRepository.findByIsni(ISNI)).thenReturn(Optional.of(author(1L, "old@test.com", "b")));
        when(authorRepository.save(author.withId(1L))).thenReturn(author.withId(1L));

        authorService.update(author);
        verify(eventPublisher).publish(changed("new@test.com", Set.of(), Set.of(), Set.of("b")));
    }

    @Test
    void update_keepsTheStoredCopyOfAKeptPublication() {
        Author author = new Author(null, ISNI, "name", "surname", "a@test.com",
                Set.of(new Publication("b", "client's title", null, null, null)));
        when(authorRepository.findByIsni(ISNI)).thenReturn(Optional.of(author(1L, "a@test.com", "b")));
        when(authorRepository.save(author(1L, "a@test.com", "b"))).thenReturn(author(1L, "a@test.com", "b"));

        assertThat(authorService.update(author).publications()).containsExactly(publication("b"));
    }

    @Test
    void update_unknownAuthor() {
        when(authorRepository.findByIsni(ISNI)).thenReturn(Optional.empty());
        assertThrows(AuthorNotFoundException.class, () -> authorService.update(author(null, "x@test.com", "a")));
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
        when(authorRepository.findByIsni(ISNI)).thenReturn(Optional.of(author(1L, "a@test.com", "c", "e")));
        authorService.deleteByIsni(ISNI);
        verify(authorRepository).deleteByIsni(ISNI);
        verify(eventPublisher).publish(changed("a@test.com", Set.of(), Set.of("c", "e"), Set.of()));
    }

    @Test
    void deleteByIsni_notFound() {
        when(authorRepository.findByIsni(ISNI)).thenReturn(Optional.empty());
        assertThrows(AuthorNotFoundException.class, () -> authorService.deleteByIsni(ISNI));
        verify(authorRepository, never()).deleteByIsni(any());
    }
}
