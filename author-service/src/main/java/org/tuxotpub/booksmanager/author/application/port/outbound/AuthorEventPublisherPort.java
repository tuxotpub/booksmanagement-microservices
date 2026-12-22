package org.tuxotpub.booksmanager.author.application.port.outbound;

import org.tuxotpub.booksmanager.author.domain.AuthorPublicationsChanged;
import org.tuxotpub.booksmanager.author.domain.PublicationAuthorsConfirmed;
import org.tuxotpub.booksmanager.author.domain.PublicationAuthorsRejected;

/**
 * Driven port: publishes author events to other services.
 *
 * <p>Must be called inside the transaction that changes the author: the implementation
 * (transactional outbox) stores the event in that transaction, so it is published if and only if
 * the change commits.
 */
public interface AuthorEventPublisherPort {

  /** Saga step: this author's publication references changed. */
  void publish(AuthorPublicationsChanged event);

  /**
   * Saga reply: references publication-service asked for were made here; it marks them confirmed.
   */
  void publish(PublicationAuthorsConfirmed event);

  /**
   * Saga reply: references publication-service asked for could not be made here; it must
   * compensate.
   */
  void publish(PublicationAuthorsRejected event);
}
