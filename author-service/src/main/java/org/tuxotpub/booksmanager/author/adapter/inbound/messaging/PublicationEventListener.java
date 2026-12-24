package org.tuxotpub.booksmanager.author.adapter.inbound.messaging;

import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.tuxotpub.booksmanager.author.application.port.inbound.PublicationSyncUseCase;
import org.tuxotpub.booksmanager.author.domain.Isni;
import org.tuxotpub.booksmanager.common.logging.CorrelationId;
import tools.jackson.databind.json.JsonMapper;

/**
 * Inbound messaging adapter: consumes publication-service's own changes ({@code
 * PublicationAuthorsChanged}, key = ISBN), published by Debezium from its outbox, and hands them to
 * the {@link PublicationSyncUseCase}. Its saga replies have their own consumer: {@link
 * PublicationReplyListener}.
 *
 * <p>Delivery is at-least-once; the use case is idempotent.
 */
@Component
@RequiredArgsConstructor
public class PublicationEventListener {

  public static final String EVENTS_TOPIC = "publication.events";
  public static final String PUBLICATION_AUTHORS_CHANGED = "PublicationAuthorsChanged";

  private final PublicationSyncUseCase publicationSync;
  private final JsonMapper jsonMapper;

  /**
   * Its own consumer group (prefix: {@code spring.kafka.consumer.group-id}), so the two listeners
   * don't rebalance each other.
   */
  @KafkaListener(topics = EVENTS_TOPIC, groupId = "${spring.kafka.consumer.group-id}-events")
  @CorrelationId(EventRecords.CORRELATION_ID)
  public void onMessage(ConsumerRecord<String, String> record) {
    EventRecords.handle(
        record,
        (eventType, value) -> {
          if (PUBLICATION_AUTHORS_CHANGED.equals(eventType)) {
            PublicationAuthorsChangedMessage message =
                jsonMapper.readValue(value, PublicationAuthorsChangedMessage.class);
            publicationSync.onPublicationAuthorsChanged(
                message.publication(),
                EventRecords.keys(message.addedIsnis(), Isni::new),
                EventRecords.keys(message.removedIsnis(), Isni::new),
                EventRecords.keys(message.keptIsnis(), Isni::new));
          } else {
            EventRecords.logIgnored(record, eventType);
          }
        });
  }
}
