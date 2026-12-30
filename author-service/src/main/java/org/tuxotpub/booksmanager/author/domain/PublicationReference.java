package org.tuxotpub.booksmanager.author.domain;

import java.time.LocalDate;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
import lombok.experimental.Accessors;

/**
 * An author's reference to a publication of publication-service (entity inside the {@link Author}
 * aggregate, immutable): the publication's public key {@code isbn}, a copy of its details and the
 * saga {@code status} of the link.
 *
 * <p>publication-service owns the details; the copy is taken from the client while the reference is
 * pending and replaced by publication-service's own data when it confirms the reference or the
 * publication changes (saga, see {@code PublicationSyncService}). Rows stored before the copy
 * existed have only the ISBN (details null).
 *
 * <p>Two references are equal if they have the same ISBN, so a set holds a publication only once.
 * Compare the details and the status with {@link #hasSameStateAs}.
 */
@Builder
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Getter
@Accessors(fluent = true)
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@ToString
public final class PublicationReference {

  /** The public key, the only field compared by {@code equals}. */
  @EqualsAndHashCode.Include
  private final Isbn isbn;

  private final String title;
  private final String description;
  private final LocalDate releaseDate;
  private final String type;

  /** Whether publication-service confirmed or rejected the link; pending until it says so. */
  @Builder.Default
  private final ReferenceStatus status = ReferenceStatus.PENDING;

  /** Whether publication-service has neither confirmed nor rejected the link yet. */
  public boolean isPending() {
    return status == ReferenceStatus.PENDING;
  }

  /** Whether publication-service rejected the link (it doesn't know the publication). */
  public boolean isRejected() {
    return status == ReferenceStatus.REJECTED;
  }

  /** A copy that awaits publication-service's confirmation. */
  public PublicationReference pending() {
    return withStatus(ReferenceStatus.PENDING);
  }

  /** A copy that publication-service confirmed. */
  public PublicationReference confirmed() {
    return withStatus(ReferenceStatus.CONFIRMED);
  }

  /** A copy that publication-service rejected. */
  public PublicationReference rejected() {
    return withStatus(ReferenceStatus.REJECTED);
  }

  /**
   * A copy with the details of {@code update} (same ISBN) and this status. An update without
   * details (only its ISBN, e.g. from a message of an older version) changes nothing.
   */
  public PublicationReference withDetailsOf(PublicationReference update) {
    if (update.title == null) {
      return this;
    }
    return new PublicationReference(
        isbn, update.title, update.description, update.releaseDate, update.type, status);
  }

  /** Whether all fields are equal, not only the ISBN. */
  public boolean hasSameStateAs(PublicationReference other) {
    return isbn.equals(other.isbn)
        && Objects.equals(title, other.title)
        && Objects.equals(description, other.description)
        && Objects.equals(releaseDate, other.releaseDate)
        && Objects.equals(type, other.type)
        && status == other.status;
  }

  private PublicationReference withStatus(ReferenceStatus status) {
    return new PublicationReference(isbn, title, description, releaseDate, type, status);
  }
}
