package org.tuxotpub.booksmanager.author.domain;

import static org.mockito.ArgumentMatchers.argThat;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Test support for authors, whose {@code equals} compares only the ISNI. */
public final class TestAuthors {

  private TestAuthors() {}

  /** An argument with the same state as {@code expected}, not only the same ISNI. */
  public static Author sameState(Author expected) {
    return argThat(author -> author != null && author.hasSameStateAs(expected));
  }

  /** A copy of {@code author} in which exactly the given references are pending. */
  public static Author withPending(Author author, String... isbns) {
    Set<Isbn> pending = TestPublications.isbns(isbns);
    return Author.builder()
        .id(author.id())
        .isni(author.isni())
        .name(author.name())
        .surname(author.surname())
        .email(author.email())
        .publications(
            author.publications().stream()
                .map(it -> pending.contains(it.isbn()) ? it.pending() : it.confirmed())
                .collect(Collectors.toCollection(LinkedHashSet::new)))
        .build();
  }

  /** A copy of {@code author} in which the given references are rejected, the others unchanged. */
  public static Author withRejected(Author author, String... isbns) {
    Set<Isbn> rejected = TestPublications.isbns(isbns);
    return Author.builder()
        .id(author.id())
        .isni(author.isni())
        .name(author.name())
        .surname(author.surname())
        .email(author.email())
        .publications(
            author.publications().stream()
                .map(it -> rejected.contains(it.isbn()) ? it.rejected() : it)
                .collect(Collectors.toCollection(LinkedHashSet::new)))
        .build();
  }

  /** The ISBNs of the pending references, in order. */
  public static List<String> pendingIsbns(Author author) {
    return author.publications().stream()
        .filter(PublicationReference::isPending)
        .map(it -> it.isbn().value())
        .toList();
  }

  /** The ISNIs as value objects, order kept. */
  public static Set<Isni> isnis(String... isnis) {
    return Arrays.stream(isnis).map(Isni::new).collect(Collectors.toCollection(LinkedHashSet::new));
  }
}
