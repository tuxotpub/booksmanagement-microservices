package org.tuxotpub.booksmanager.author.adapter.inbound.messaging;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.LocalDate;
import java.util.List;
import org.tuxotpub.booksmanager.author.domain.Publication;

/**
 * Wire format of publication-service's {@code PublicationAuthorsChanged} event (topic {@code
 * publication.events}): the publication's ISBN and current details, and the changed author
 * references. Missing lists mean no change; missing details (messages of an older version) leave
 * the authors' copy as it is.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PublicationAuthorsChangedMessage(
    String isbn,
    String title,
    String description,
    LocalDate releaseDate,
    String type,
    List<String> addedIsnis,
    List<String> removedIsnis,
    List<String> keptIsnis) {

  /** Copies the lists; an absent one becomes empty. */
  public PublicationAuthorsChangedMessage {
    addedIsnis = addedIsnis == null ? List.of() : List.copyOf(addedIsnis);
    removedIsnis = removedIsnis == null ? List.of() : List.copyOf(removedIsnis);
    keptIsnis = keptIsnis == null ? List.of() : List.copyOf(keptIsnis);
  }

  /** Converts the details to the domain's copy of the publication. */
  public Publication publication() {
    return new Publication(isbn, title, description, releaseDate, type);
  }
}
