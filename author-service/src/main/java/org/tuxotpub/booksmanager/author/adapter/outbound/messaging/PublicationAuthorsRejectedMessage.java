package org.tuxotpub.booksmanager.author.adapter.outbound.messaging;

import java.util.List;
import org.tuxotpub.booksmanager.author.domain.Isni;
import org.tuxotpub.booksmanager.author.domain.PublicationAuthorsRejected;

/**
 * Wire format of {@link PublicationAuthorsRejected} on topic {@code author.replies} (see {@link
 * AuthorPublicationsChangedMessage}).
 */
public record PublicationAuthorsRejectedMessage(String isbn, List<String> rejectedIsnis) {

  /** Converts the event, with sorted ISNIs. */
  public static PublicationAuthorsRejectedMessage of(PublicationAuthorsRejected event) {
    return new PublicationAuthorsRejectedMessage(
        event.publicationIsbn().value(),
        event.authorIsnis().stream().map(Isni::value).sorted().toList());
  }
}
