package org.tuxotpub.booksmanager.author.adapter.outbound.messaging;

import java.util.List;

import org.tuxotpub.booksmanager.author.domain.PublicationAuthorsRejected;

/** Outbox payload of {@link PublicationAuthorsRejected} (see {@link AuthorPublicationsChangedMessage}). */
public record PublicationAuthorsRejectedMessage(String isbn, List<String> rejectedIsnis) {

    public static PublicationAuthorsRejectedMessage of(PublicationAuthorsRejected event) {
        return new PublicationAuthorsRejectedMessage(
                event.publicationIsbn(), event.authorIsnis().stream().sorted().toList());
    }
}
