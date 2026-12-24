package org.tuxotpub.booksmanager.author.domain;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Saga reply to publication-service: publication {@code publicationIsbn} added references to {@code
 * authors}; these authors exist and now reference the publication too, so publication-service marks
 * the references confirmed and takes over their details (name, surname, email; this service owns
 * them). At most one author per ISNI (authors with the same ISNI are equal).
 */
public record PublicationAuthorsConfirmed(Isbn publicationIsbn, Set<Author> authors) {

  /** Requires the ISBN and copies the authors, keeping their order. */
  public PublicationAuthorsConfirmed {
    Objects.requireNonNull(publicationIsbn, "publicationIsbn");
    authors = Collections.unmodifiableSet(new LinkedHashSet<>(authors));
  }

  /** The ISNIs of the confirmed authors, in order. */
  public Set<Isni> authorIsnis() {
    Set<Isni> isnis = new LinkedHashSet<>();
    authors.forEach(author -> isnis.add(author.isni()));
    return isnis;
  }
}
