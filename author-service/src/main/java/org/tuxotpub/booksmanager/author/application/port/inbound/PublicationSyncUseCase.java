package org.tuxotpub.booksmanager.author.application.port.inbound;

import java.util.Set;
import org.tuxotpub.booksmanager.author.domain.Isbn;
import org.tuxotpub.booksmanager.author.domain.Isni;
import org.tuxotpub.booksmanager.author.domain.PublicationReference;

/**
 * Driving port for publication-service's saga messages: the author side of the reference saga. Each
 * {@code *Changed} event is answered with a {@code *Confirmed} reply for the added references that
 * could be made (the originator marks them confirmed) and a {@code *Rejected} reply for the others
 * (the originator compensates). Both directions run over Kafka: publication-service's changes and
 * its replies to this service's changes arrive on its topics, this service's changes and replies go
 * to its own. Publications are identified by ISBN, authors by ISNI; the messages also carry the
 * details of the sender's own aggregate, which the receiver copies onto its references.
 */
public interface PublicationSyncUseCase {

  /**
   * Saga participant: {@code publication} (ISBN + its current details) now references the authors
   * {@code addedAuthorIsnis} and no longer {@code removedAuthorIsnis}; add / remove it on those
   * authors (added ones as confirmed) and refresh its details on the authors {@code
   * keptAuthorIsnis}. Replies with {@code PublicationAuthorsConfirmed} (with their details) for the
   * added authors that exist and {@code PublicationAuthorsRejected} for those that don't; removed
   * or kept authors that don't exist are skipped. An author whose last linked publication is
   * removed (e.g. it was deleted) is deleted, even if rejected references remain. Idempotent.
   * Publishes no {@code AuthorPublicationsChanged} (that would echo the change back).
   */
  void onPublicationAuthorsChanged(
      PublicationReference publication,
      Set<Isni> addedAuthorIsnis,
      Set<Isni> removedAuthorIsnis,
      Set<Isni> keptAuthorIsnis);

  /**
   * Saga confirmation: publication-service linked {@code confirmed}; they are no longer pending and
   * get publication-service's details. Idempotent.
   */
  void onAuthorPublicationsConfirmed(Isni authorIsni, Set<PublicationReference> confirmed);

  /**
   * Saga compensation: publication-service rejected {@code rejectedIsbns} (they don't exist there),
   * so mark them as rejected on author {@code authorIsni} if still pending. Idempotent; publishes
   * nothing (the other side never linked them).
   */
  void onAuthorPublicationsRejected(Isni authorIsni, Set<Isbn> rejectedIsbns);
}
