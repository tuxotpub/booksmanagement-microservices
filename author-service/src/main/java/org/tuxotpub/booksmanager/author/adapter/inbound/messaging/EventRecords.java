package org.tuxotpub.booksmanager.author.adapter.inbound.messaging;

import java.nio.charset.StandardCharsets;
import java.util.function.BiConsumer;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.MDC;

/**
 * What {@link PublicationEventListener} and {@link PublicationReplyListener} do alike with a
 * record.
 */
@Slf4j
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class EventRecords {

  public static final String EVENT_TYPE_HEADER = "eventType";

  /** MDC key of the correlation id, the same as for HTTP requests (CorrelationIdFilter). */
  public static final String MDC_KEY = "correlationId";

  /**
   * Passes the record's event type (null without the header) and value to the handler; empty
   * records are ignored. Every log line meanwhile (listener, use case, outbox publisher) carries
   * the record's coordinates.
   */
  static void handle(ConsumerRecord<String, String> record, BiConsumer<String, String> handler) {
    String correlationId = record.topic() + "-" + record.partition() + "@" + record.offset();
    try (MDC.MDCCloseable ignored = MDC.putCloseable(MDC_KEY, correlationId)) {
      if (record.value() == null) {
        log.debug("Ignoring empty record on {} (key {})", record.topic(), record.key());
        return;
      }
      Header header = record.headers().lastHeader(EVENT_TYPE_HEADER);
      String eventType =
          header == null || header.value() == null
              ? null
              : new String(header.value(), StandardCharsets.UTF_8);
      log.debug("Received {} (key {})", eventType, record.key());
      handler.accept(eventType, record.value());
    }
  }

  static void logIgnored(ConsumerRecord<String, String> record, String eventType) {
    log.debug("Ignoring event type {} on {} (key {})", eventType, record.topic(), record.key());
  }
}
