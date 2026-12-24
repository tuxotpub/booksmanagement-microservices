package org.tuxotpub.booksmanager.author.adapter.inbound.messaging;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.tuxotpub.booksmanager.author.domain.Isbn;
import org.tuxotpub.booksmanager.author.domain.PublicationReference;
import org.tuxotpub.booksmanager.author.domain.ReferenceStatus;

/**
 * Wire format of publication-service's {@code AuthorPublicationsConfirmed} saga reply (topic {@code
 * publication.events}): of the publications author {@code isni} added, {@code confirmedIsbns} exist
 * and are linked; {@code publications} holds the same publications with their details.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AuthorPublicationsConfirmedMessage(
    String isni, List<String> confirmedIsbns, List<PublicationDetailsMessage> publications) {

  /** Copies the lists; an absent one becomes empty. */
  public AuthorPublicationsConfirmedMessage {
    confirmedIsbns = confirmedIsbns == null ? List.of() : List.copyOf(confirmedIsbns);
    publications = publications == null ? List.of() : List.copyOf(publications);
  }

  /**
   * The confirmed publications with their details; an ISBN without details stands for itself alone.
   */
  public Set<PublicationReference> confirmedPublications() {
    Set<PublicationReference> confirmed = new LinkedHashSet<>();
    publications.forEach(it -> confirmed.add(it.publication()));
    // a set holds an ISBN only once: this adds just those without details
    confirmedIsbns.forEach(isbn ->
        confirmed.add(
            PublicationReference.builder()
                .isbn(new Isbn(isbn))
                .status(ReferenceStatus.CONFIRMED)
                .build()));
    return confirmed;
  }
}
