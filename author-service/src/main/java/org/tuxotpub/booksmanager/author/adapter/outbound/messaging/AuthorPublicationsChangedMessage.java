package org.tuxotpub.booksmanager.author.adapter.outbound.messaging;

import java.util.List;
import org.tuxotpub.booksmanager.author.domain.AuthorPublicationsChanged;
import org.tuxotpub.booksmanager.author.domain.Isbn;

/**
 * Wire format (JSON) of {@link AuthorPublicationsChanged} on topic {@code author.events}: the
 * outbox payload, which Debezium publishes as-is. Keep the wire formats stable (add fields only):
 * publication-service reads them, and reply rows may wait in {@code bm.reply_outbox} across a
 * deployment. They carry public keys (author ISNI, publication ISBN) and the author's details,
 * never database ids.
 */
public record AuthorPublicationsChangedMessage(
    String isni,
    String name,
    String surname,
    String email,
    List<String> addedIsbns,
    List<String> removedIsbns,
    List<String> keptIsbns) {

  /** Copies the lists; an absent one becomes empty. */
  public AuthorPublicationsChangedMessage {
    addedIsbns = addedIsbns == null ? List.of() : List.copyOf(addedIsbns);
    removedIsbns = removedIsbns == null ? List.of() : List.copyOf(removedIsbns);
    keptIsbns = keptIsbns == null ? List.of() : List.copyOf(keptIsbns);
  }

  /** Converts the event, with sorted ISBNs. */
  public static AuthorPublicationsChangedMessage of(AuthorPublicationsChanged event) {
    return new AuthorPublicationsChangedMessage(
        event.authorIsni().value(),
        event.name(),
        event.surname(),
        event.email(),
        event.addedPublicationIsbns().stream().map(Isbn::value).sorted().toList(),
        event.removedPublicationIsbns().stream().map(Isbn::value).sorted().toList(),
        event.keptPublicationIsbns().stream().map(Isbn::value).sorted().toList());
  }
}
