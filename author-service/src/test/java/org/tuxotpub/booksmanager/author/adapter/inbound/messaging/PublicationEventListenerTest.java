package org.tuxotpub.booksmanager.author.adapter.inbound.messaging;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Set;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.tuxotpub.booksmanager.author.application.port.inbound.PublicationSyncUseCase;
import org.tuxotpub.booksmanager.author.domain.Publication;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class PublicationEventListenerTest {

    private static final String A1 = "0000000121000016";
    private static final String A2 = "0000000121000024";
    private static final String A3 = "0000000121000032";

    @Mock
    private PublicationSyncUseCase publicationSync;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    private static ConsumerRecord<String, String> record(String eventType, String value) {
        ConsumerRecord<String, String> record = new ConsumerRecord<>(PublicationEventListener.TOPIC, 0, 0L, "isbn9", value);
        if (eventType != null) {
            record.headers().add(PublicationEventListener.EVENT_TYPE_HEADER, eventType.getBytes(StandardCharsets.UTF_8));
        }
        return record;
    }

    @Test
    void appliesPublicationAuthorsChanged() {
        new PublicationEventListener(publicationSync, jsonMapper).onMessage(record(
                "PublicationAuthorsChanged",
                """
                {"isbn":"isbn9","title":"Title9","description":"d","releaseDate":"2020-01-02","type":"book",
                 "addedIsnis":["%s","%s"],"removedIsnis":["%s"],"keptIsnis":["%s"],"futureField":true}"""
                        .formatted(A1, A2, A3, A3)));
        verify(publicationSync).onPublicationAuthorsChanged(
                new Publication("isbn9", "Title9", "d", LocalDate.of(2020, 1, 2), "book"), Set.of(A1, A2), Set.of(A3), Set.of(A3));
    }

    @Test
    void missingListsMeanNoChangeAndMissingDetailsAreNull() {
        // a message of the version before the details
        new PublicationEventListener(publicationSync, jsonMapper)
                .onMessage(record("PublicationAuthorsChanged", "{\"isbn\":\"isbn9\",\"addedIsnis\":[\"" + A1 + "\"]}"));
        verify(publicationSync).onPublicationAuthorsChanged(new Publication("isbn9"), Set.of(A1), Set.of(), Set.of());
    }

    @Test
    void ignoresOtherEventTypesAndTombstones() {
        PublicationEventListener listener = new PublicationEventListener(publicationSync, jsonMapper);
        listener.onMessage(record("SomethingElse", "{\"isbn\":\"isbn9\"}"));
        // the saga replies are gRPC answers now; a stray one on the topic is ignored
        listener.onMessage(record("AuthorPublicationsConfirmed", "{\"isni\":\"" + A1 + "\",\"confirmedIsbns\":[\"isbn7\"]}"));
        listener.onMessage(record(null, "{\"isbn\":\"isbn9\"}"));
        listener.onMessage(record("PublicationAuthorsChanged", null));
        verifyNoInteractions(publicationSync);
    }
}
