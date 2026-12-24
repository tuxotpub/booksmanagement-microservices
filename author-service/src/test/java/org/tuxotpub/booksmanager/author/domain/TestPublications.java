package org.tuxotpub.booksmanager.author.domain;

import static org.mockito.ArgumentMatchers.argThat;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Collectors;

/** Test data: confirmed references to publications with details derived from their ISBN. */
public final class TestPublications {

  private TestPublications() {}

  /** The publication {@code isbn} with the title {@code "title " + isbn}. */
  public static PublicationReference publication(String isbn) {
    return publication(
        isbn, "title " + isbn, "description " + isbn, LocalDate.of(2020, 1, 2), "book");
  }

  /** The publication {@code isbn} with only a title; null = without details. */
  public static PublicationReference publication(String isbn, String title) {
    return publication(isbn, title, null, null, null);
  }

  /** The publication {@code isbn} with these details. */
  public static PublicationReference publication(
      String isbn, String title, String description, LocalDate releaseDate, String type) {
    return PublicationReference.builder()
        .isbn(new Isbn(isbn))
        .title(title)
        .description(description)
        .releaseDate(releaseDate)
        .type(type)
        .status(ReferenceStatus.CONFIRMED)
        .build();
  }

  /** {@link #publication(String)} of each ISBN, order kept. */
  public static Set<PublicationReference> publications(String... isbns) {
    return Arrays.stream(isbns)
        .map(TestPublications::publication)
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  /** The ISBNs as value objects, order kept. */
  public static Set<Isbn> isbns(String... isbns) {
    return Arrays.stream(isbns).map(Isbn::new).collect(Collectors.toCollection(LinkedHashSet::new));
  }

  /** An argument with the same state as {@code expected}, not only the same ISBN. */
  public static PublicationReference sameState(PublicationReference expected) {
    return argThat(actual -> actual != null && actual.hasSameStateAs(expected));
  }

  /** An argument with exactly these references, compared by state, not only by ISBN. */
  public static Set<PublicationReference> sameStates(PublicationReference... expected) {
    return argThat(actual ->
        actual != null
            && actual.size() == expected.length
            && Arrays.stream(expected)
                .allMatch(it -> actual.stream().anyMatch(it::hasSameStateAs)));
  }
}
