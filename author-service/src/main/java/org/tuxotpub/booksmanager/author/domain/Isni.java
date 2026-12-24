package org.tuxotpub.booksmanager.author.domain;

import java.util.Objects;

/**
 * The public key of an author (value object): not blank, its format isn't checked. A type of
 * its own, so an ISNI and an ISBN can't be mixed up; the adapters convert it from and to the plain
 * string.
 */
public record Isni(String value) {

  /** Refuses a missing or blank value. */
  public Isni {
    if (Objects.requireNonNull(value, "isni").isBlank()) {
      throw new IllegalArgumentException("Blank ISNI");
    }
  }

  /** The plain key (for messages and logs). */
  @Override
  public String toString() {
    return value;
  }
}
