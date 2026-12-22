package org.tuxotpub.booksmanager.author.domain;

import java.time.LocalDate;
import java.util.Objects;

/**
 * A publication of publication-service as an author knows it: its public key {@code isbn} plus a
 * copy of its details. publication-service owns them; this copy is taken from the client while the
 * reference is pending and replaced by publication-service's own data when it confirms the
 * reference or the publication changes (saga, see {@code PublicationSyncService}). Rows stored
 * before the copy existed have only the ISBN (details null).
 */
public record Publication(
    String isbn, String title, String description, LocalDate releaseDate, String type) {

  /** Requires the ISBN. */
  public Publication {
    Objects.requireNonNull(isbn, "isbn");
  }

  /** A publication known by its ISBN only. */
  public Publication(String isbn) {
    this(isbn, null, null, null, null);
  }
}
