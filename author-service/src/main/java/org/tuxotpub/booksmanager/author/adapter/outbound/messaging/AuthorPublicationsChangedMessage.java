package org.tuxotpub.booksmanager.author.adapter.outbound.messaging;

import java.util.List;

import org.tuxotpub.booksmanager.author.domain.AuthorPublicationsChanged;

/**
 * Outbox payload (JSON) of {@link AuthorPublicationsChanged}, read back by {@link OutboxRelay} and sent as the gRPC
 * request of publication-grpc-api. Keep the outbox payloads readable by the relay of the next version: rows may wait
 * in the table across a deployment (rows of the version before the author's details have none: null, lists empty).
 * They carry public keys (author ISNI, publication ISBN) and the author's details, never database ids.
 */
public record AuthorPublicationsChangedMessage(
        String isni,
        String name,
        String surname,
        String email,
        List<String> addedIsbns,
        List<String> removedIsbns,
        List<String> keptIsbns) {

    public AuthorPublicationsChangedMessage {
        addedIsbns = addedIsbns == null ? List.of() : List.copyOf(addedIsbns);
        removedIsbns = removedIsbns == null ? List.of() : List.copyOf(removedIsbns);
        keptIsbns = keptIsbns == null ? List.of() : List.copyOf(keptIsbns);
    }

    public static AuthorPublicationsChangedMessage of(AuthorPublicationsChanged event) {
        return new AuthorPublicationsChangedMessage(
                event.authorIsni(),
                event.name(),
                event.surname(),
                event.email(),
                event.addedPublicationIsbns().stream().sorted().toList(),
                event.removedPublicationIsbns().stream().sorted().toList(),
                event.keptPublicationIsbns().stream().sorted().toList());
    }
}
