package org.tuxotpub.booksmanager.author.adapter.outbound.messaging;

import java.util.Comparator;
import java.util.List;
import org.tuxotpub.booksmanager.author.domain.Isni;
import org.tuxotpub.booksmanager.author.domain.PublicationAuthorsConfirmed;

/**
 * Wire format of {@link PublicationAuthorsConfirmed} on topic {@code author.replies} (see {@link
 * AuthorPublicationsChangedMessage}): {@code confirmedIsnis} and the same authors with their
 * details ({@code authors}; empty in rows of the version before the details).
 */
public record PublicationAuthorsConfirmedMessage(
    String isbn, List<String> confirmedIsnis, List<AuthorDetailsMessage> authors) {

  /** Copies the lists; an absent one becomes empty. */
  public PublicationAuthorsConfirmedMessage {
    confirmedIsnis = confirmedIsnis == null ? List.of() : List.copyOf(confirmedIsnis);
    authors = authors == null ? List.of() : List.copyOf(authors);
  }

  /** Converts the event, sorted by ISNI. */
  public static PublicationAuthorsConfirmedMessage of(PublicationAuthorsConfirmed event) {
    return new PublicationAuthorsConfirmedMessage(
        event.publicationIsbn().value(),
        event.authorIsnis().stream().map(Isni::value).sorted().toList(),
        event.authors().stream()
            .map(AuthorDetailsMessage::of)
            .sorted(Comparator.comparing(AuthorDetailsMessage::isni))
            .toList());
  }
}
