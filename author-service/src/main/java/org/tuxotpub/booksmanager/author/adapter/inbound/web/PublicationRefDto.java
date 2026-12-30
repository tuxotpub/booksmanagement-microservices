package org.tuxotpub.booksmanager.author.adapter.inbound.web;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import org.tuxotpub.booksmanager.author.domain.ReferenceStatus;

/**
 * A publication of publication-service referenced by an author: its ISBN and its details, validated
 * like publication-service's own publication. publication-service owns the details: the client's
 * are taken only for a new (pending) reference and replaced by publication-service's when it
 * confirms it; for a kept reference they are ignored.
 *
 * @param status response only (accepted but ignored on input): PENDING until publication-service
 *     confirmed (CONFIRMED) or rejected (REJECTED, unknown there) the reference
 */
public record PublicationRefDto(
    @NotBlank @Size(max = AuthorDto.MAX_LENGTH) String isbn,
    @NotBlank @Size(max = AuthorDto.MAX_LENGTH) String title,
    @Size(max = AuthorDto.MAX_LENGTH) String description,
    @JsonFormat(pattern = "dd.MM.yyyy") LocalDate releaseDate,
    @Size(max = AuthorDto.MAX_LENGTH) String type,
    ReferenceStatus status) {

  /** Creates a reference without a status. */
  public PublicationRefDto(
      String isbn, String title, String description, LocalDate releaseDate, String type) {
    this(isbn, title, description, releaseDate, type, null);
  }
}
