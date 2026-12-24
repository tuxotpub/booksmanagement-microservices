package org.tuxotpub.booksmanager.author.adapter.inbound.messaging;

import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.tuxotpub.booksmanager.author.application.port.inbound.PublicationSyncUseCase;
import org.tuxotpub.booksmanager.author.domain.Isbn;
import org.tuxotpub.booksmanager.author.domain.Isni;
import org.tuxotpub.booksmanager.common.logging.CorrelationId;
import tools.jackson.databind.json.JsonMapper;

/**
 * Inbound messaging adapter: consumes publication-service's saga replies to this service's changes
 * ({@code AuthorPublicationsConfirmed}/{@code AuthorPublicationsRejected}, key = the author's
 * ISNI), sent by its outbox relay, and hands them to the {@link PublicationSyncUseCase}. Its own
 * changes have their own consumer: {@link PublicationEventListener}.
 *
 * <p>Delivery is at-least-once; the use case is idempotent.
 */
@Component
@RequiredArgsConstructor
public class PublicationReplyListener {

  public static final String REPLIES_TOPIC = "publication.replies";
  public static final String AUTHOR_PUBLICATIONS_CONFIRMED = "AuthorPublicationsConfirmed";
  public static final String AUTHOR_PUBLICATIONS_REJECTED = "AuthorPublicationsRejected";

  private final PublicationSyncUseCase publicationSync;
  private final JsonMapper jsonMapper;

  /**
   * Its own consumer group (prefix: {@code spring.kafka.consumer.group-id}), so the two listeners
   * don't rebalance each other.
   */
  @KafkaListener(topics = REPLIES_TOPIC, groupId = "${spring.kafka.consumer.group-id}-replies")
  @CorrelationId(EventRecords.CORRELATION_ID)
  public void onMessage(ConsumerRecord<String, String> record) {
    EventRecords.handle(
        record,
        (eventType, value) -> {
          if (AUTHOR_PUBLICATIONS_CONFIRMED.equals(eventType)) {
            AuthorPublicationsConfirmedMessage message =
                jsonMapper.readValue(value, AuthorPublicationsConfirmedMessage.class);
            publicationSync.onAuthorPublicationsConfirmed(
                new Isni(message.isni()), message.confirmedPublications());
          } else if (AUTHOR_PUBLICATIONS_REJECTED.equals(eventType)) {
            AuthorPublicationsRejectedMessage message =
                jsonMapper.readValue(value, AuthorPublicationsRejectedMessage.class);
            publicationSync.onAuthorPublicationsRejected(
                new Isni(message.isni()), EventRecords.keys(message.rejectedIsbns(), Isbn::new));
          } else {
            EventRecords.logIgnored(record, eventType);
          }
        });
  }
}
