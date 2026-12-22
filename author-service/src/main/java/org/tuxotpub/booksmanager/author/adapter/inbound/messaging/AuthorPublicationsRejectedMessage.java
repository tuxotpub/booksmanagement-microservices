package org.tuxotpub.booksmanager.author.adapter.inbound.messaging;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

/**
 * Wire format of publication-service's {@code AuthorPublicationsRejected} saga reply (topic {@code
 * publication.events}): the publications {@code rejectedIsbns} that author {@code isni} added don't
 * exist there.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AuthorPublicationsRejectedMessage(String isni, List<String> rejectedIsbns) {

  /** Copies the list; an absent one becomes empty. */
  public AuthorPublicationsRejectedMessage {
    rejectedIsbns = rejectedIsbns == null ? List.of() : List.copyOf(rejectedIsbns);
  }
}
