package org.tuxotpub.booksmanager.author.domain;

import java.util.Objects;

/**
 * The public key of a publication (value object): not blank, its format isn't checked. A type of
 * its own, so an ISNI and an ISBN can't be mixed up; the adapters convert it from and to the plain
 * string.
 */
public record Isbn(String value) {

  /** Refuses a missing or blank value. */
  public Isbn {
    if (Objects.requireNonNull(value, "isbn").isBlank()) {
      throw new IllegalArgumentException("Blank ISBN");
    }
  }

  /** The plain key (for messages and logs). */
  @Override
  public String toString() {
    return value;
  }
}
