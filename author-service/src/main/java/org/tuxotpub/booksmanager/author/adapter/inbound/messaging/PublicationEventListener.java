package org.tuxotpub.booksmanager.author.adapter.inbound.messaging;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.MDC;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.tuxotpub.booksmanager.author.application.port.inbound.PublicationSyncUseCase;
import tools.jackson.databind.json.JsonMapper;

/**
 * Inbound messaging adapter: consumes publication-service's events (published by Debezium from its outbox)
 * and hands them to the {@link PublicationSyncUseCase}, dispatching on the {@code eventType} header.
 * Delivery is at-least-once; the use case is idempotent. (The replies to this service's own changes are not on
 * Kafka: they are the answers of the gRPC calls, see {@code OutboxRelay}.)
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PublicationEventListener {

    public static final String TOPIC = "publication.events";
    public static final String EVENT_TYPE_HEADER = "eventType";
    public static final String PUBLICATION_AUTHORS_CHANGED = "PublicationAuthorsChanged";
    /** MDC key of the correlation id, the same as for HTTP requests (CorrelationIdFilter). */
    public static final String MDC_KEY = "correlationId";

    private final PublicationSyncUseCase publicationSync;
    private final JsonMapper jsonMapper;

    @KafkaListener(topics = TOPIC)
    public void onMessage(ConsumerRecord<String, String> record) {
        // every log line of this record (here, in the use case, in the outbox publisher) carries its coordinates
        String correlationId = record.topic() + "-" + record.partition() + "@" + record.offset();
        try (MDC.MDCCloseable ignored = MDC.putCloseable(MDC_KEY, correlationId)) {
            handle(record);
        }
    }

    private void handle(ConsumerRecord<String, String> record) {
        Header header = record.headers().lastHeader(EVENT_TYPE_HEADER);
        String eventType = header == null || header.value() == null ? null : new String(header.value(), StandardCharsets.UTF_8);
        String value = record.value();
        if (value != null) log.debug("Received {} (key {})", eventType, record.key());
        if (value == null) {
            log.debug("Ignoring empty record on {} (key {})", record.topic(), record.key());
        } else if (PUBLICATION_AUTHORS_CHANGED.equals(eventType)) {
            PublicationAuthorsChangedMessage message = jsonMapper.readValue(value, PublicationAuthorsChangedMessage.class);
            publicationSync.onPublicationAuthorsChanged(
                    message.publication(),
                    new LinkedHashSet<>(message.addedIsnis()),
                    new LinkedHashSet<>(message.removedIsnis()),
                    new LinkedHashSet<>(message.keptIsnis()));
        } else {
            log.debug("Ignoring event type {} on {} (key {})", eventType, record.topic(), record.key());
        }
    }
}
