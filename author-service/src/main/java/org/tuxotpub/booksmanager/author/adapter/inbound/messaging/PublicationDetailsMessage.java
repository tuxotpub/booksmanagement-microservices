package org.tuxotpub.booksmanager.author.adapter.inbound.messaging;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.LocalDate;
import org.tuxotpub.booksmanager.author.domain.Isbn;
import org.tuxotpub.booksmanager.author.domain.PublicationReference;
import org.tuxotpub.booksmanager.author.domain.ReferenceStatus;

/**
 * A publication's details in a publication-service message ({@code releaseDate}: ISO-8601 date).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PublicationDetailsMessage(
    String isbn, String title, String description, LocalDate releaseDate, String type) {

  /** Converts the message to a (confirmed) reference: publication-service knows the publication. */
  public PublicationReference publication() {
    return PublicationReference.builder()
        .isbn(new Isbn(isbn))
        .title(title)
        .description(description)
        .releaseDate(releaseDate)
        .type(type)
        .status(ReferenceStatus.CONFIRMED)
        .build();
  }
}
