package org.tuxotpub.booksmanager.author.domain;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Saga reply (compensation request) to publication-service: publication {@code publicationIsbn}
 * added references to {@code authorIsnis}, but these authors don't exist here, so the links were
 * not made. publication-service compensates by removing them from the publication.
 */
public record PublicationAuthorsRejected(String publicationIsbn, Set<String> authorIsnis) {

  /** Requires the ISBN and copies the ISNIs, keeping their order. */
  public PublicationAuthorsRejected {
    Objects.requireNonNull(publicationIsbn, "publicationIsbn");
    authorIsnis = Collections.unmodifiableSet(new LinkedHashSet<>(authorIsnis));
  }
}
