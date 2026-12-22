package org.tuxotpub.booksmanager.author.adapter.inbound.messaging;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.tuxotpub.booksmanager.author.domain.Publication;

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
  public Set<Publication> confirmedPublications() {
    Map<String, Publication> confirmed = new LinkedHashMap<>();
    publications.forEach(it -> confirmed.putIfAbsent(it.isbn(), it.publication()));
    confirmedIsbns.forEach(isbn -> confirmed.putIfAbsent(isbn, new Publication(isbn)));
    return new LinkedHashSet<>(confirmed.values());
  }
}
