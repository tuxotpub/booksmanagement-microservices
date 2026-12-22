package org.tuxotpub.booksmanager.author.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Saga reply to publication-service: publication {@code publicationIsbn} added references to {@code
 * authors}; these authors exist and now reference the publication too, so publication-service marks
 * the references confirmed and takes over their details (name, surname, email; this service owns
 * them). One author per ISNI.
 */
public record PublicationAuthorsConfirmed(String publicationIsbn, Set<Author> authors) {

  /** Copies the authors, collapsing duplicate ISNIs (the first wins). */
  public PublicationAuthorsConfirmed {
    Objects.requireNonNull(publicationIsbn, "publicationIsbn");
    LinkedHashMap<String, Author> byIsni = new LinkedHashMap<>();
    authors.forEach(author -> byIsni.putIfAbsent(author.isni(), author));
    authors = Collections.unmodifiableSet(new LinkedHashSet<>(byIsni.values()));
  }

  /** The ISNIs of the confirmed authors, in order. */
  public Set<String> authorIsnis() {
    Set<String> isnis = new LinkedHashSet<>();
    authors.forEach(author -> isnis.add(author.isni()));
    return isnis;
  }
}
