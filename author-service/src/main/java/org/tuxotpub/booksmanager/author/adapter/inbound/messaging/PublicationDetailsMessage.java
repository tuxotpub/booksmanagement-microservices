package org.tuxotpub.booksmanager.author.adapter.inbound.messaging;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.LocalDate;
import org.tuxotpub.booksmanager.author.domain.Publication;

/**
 * A publication's details in a publication-service message ({@code releaseDate}: ISO-8601 date).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PublicationDetailsMessage(
    String isbn, String title, String description, LocalDate releaseDate, String type) {

  /** Converts the message to the domain's copy of the publication. */
  public Publication publication() {
    return new Publication(isbn, title, description, releaseDate, type);
  }
}
