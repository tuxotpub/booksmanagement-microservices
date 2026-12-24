package org.tuxotpub.booksmanager.author.adapter.outbound.messaging;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.tuxotpub.booksmanager.author.application.port.outbound.AuthorEventPublisherPort;
import org.tuxotpub.booksmanager.author.domain.AuthorPublicationsChanged;
import org.tuxotpub.booksmanager.author.domain.PublicationAuthorsConfirmed;
import org.tuxotpub.booksmanager.author.domain.PublicationAuthorsRejected;
import tools.jackson.databind.json.JsonMapper;

/**
 * Outbound adapter: implements {@link AuthorEventPublisherPort} with the transactional outbox
 * pattern, in the caller's transaction (hence {@code MANDATORY}), so an event exists if and only if
 * the change commits. Two outboxes:
 *
 * <ul>
 *   <li>this service's changes go to {@code bm.outbox} and are deleted again right away: Debezium
 *       reads the INSERT from the WAL and publishes it to Kafka topic {@link #EVENTS_TOPIC} once
 *       the transaction has committed (the Outbox Event Router ignores the DELETE), so the table
 *       stays empty;
 *   <li>its saga replies go to {@code bm.reply_outbox}, which {@link OutboxRelay} sends with a
 *       Kafka producer to topic {@link #REPLIES_TOPIC} (no Debezium) and empties.
 * </ul>
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
@RequiredArgsConstructor
public class AuthorOutboxEventPublisher implements AuthorEventPublisherPort {

  public static final String AGGREGATE_TYPE = "author";

  /** Topic the Debezium Outbox Event Router routes {@link #AGGREGATE_TYPE} events to. */
  public static final String EVENTS_TOPIC = AGGREGATE_TYPE + ".events";

  /** Topic {@link OutboxRelay} sends the saga replies to. */
  public static final String REPLIES_TOPIC = AGGREGATE_TYPE + ".replies";

  public static final String PUBLICATIONS_CHANGED = "AuthorPublicationsChanged";
  public static final String PUBLICATION_AUTHORS_CONFIRMED = "PublicationAuthorsConfirmed";
  public static final String PUBLICATION_AUTHORS_REJECTED = "PublicationAuthorsRejected";

  private final OutboxJpaRepository outboxRepository;
  private final ReplyOutboxJpaRepository replyOutboxRepository;
  private final JsonMapper jsonMapper;

  /** Key = the author's ISNI. */
  @Override
  public void publish(AuthorPublicationsChanged event) {
    OutboxEventEntity row =
        new OutboxEventEntity(
            AGGREGATE_TYPE,
            event.authorIsni().value(),
            PUBLICATIONS_CHANGED,
            jsonMapper.writeValueAsString(AuthorPublicationsChangedMessage.of(event)));
    // flush: the INSERT must reach the database (and so the WAL); deleting a still unflushed new
    // entity would let
    // Hibernate drop the insert altogether
    outboxRepository.saveAndFlush(row);
    outboxRepository.delete(row);
  }

  /**
   * Key = the ISBN of the publication to confirm, so replies for one publication stay ordered (same
   * partition).
   */
  @Override
  public void publish(PublicationAuthorsConfirmed event) {
    reply(
        event.publicationIsbn().value(),
        PUBLICATION_AUTHORS_CONFIRMED,
        PublicationAuthorsConfirmedMessage.of(event));
  }

  /**
   * Key = the ISBN of the publication to compensate, so replies for one publication stay ordered
   * (same partition).
   */
  @Override
  public void publish(PublicationAuthorsRejected event) {
    reply(
        event.publicationIsbn().value(),
        PUBLICATION_AUTHORS_REJECTED,
        PublicationAuthorsRejectedMessage.of(event));
  }

  private void reply(String key, String type, Object message) {
    replyOutboxRepository.saveAndFlush(
        new ReplyOutboxEventEntity(
            AGGREGATE_TYPE, key, type, jsonMapper.writeValueAsString(message)));
  }
}
