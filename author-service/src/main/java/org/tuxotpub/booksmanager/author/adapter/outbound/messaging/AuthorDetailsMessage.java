package org.tuxotpub.booksmanager.author.adapter.outbound.messaging;

import org.tuxotpub.booksmanager.author.domain.Author;

/** An author's details in an outbox payload (see {@link AuthorPublicationsChangedMessage}). */
public record AuthorDetailsMessage(String isni, String name, String surname, String email) {

  /** Converts the author's own details. */
  public static AuthorDetailsMessage of(Author author) {
    return new AuthorDetailsMessage(
        author.isni().value(), author.name(), author.surname(), author.email());
  }
}
