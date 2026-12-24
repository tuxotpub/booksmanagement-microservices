package org.tuxotpub.booksmanager.author.adapter.inbound.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.tuxotpub.booksmanager.author.domain.TestAuthors.isnis;
import static org.tuxotpub.booksmanager.author.domain.TestPublications.publication;
import static org.tuxotpub.booksmanager.author.domain.TestPublications.sameState;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.tuxotpub.booksmanager.author.application.port.inbound.PublicationSyncUseCase;
import org.tuxotpub.booksmanager.common.aop.CorrelationIdAop;
import org.tuxotpub.booksmanager.common.logging.CorrelationIdFilter;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class PublicationEventListenerTest {

  private static final String A1 = "0000000121000016";
  private static final String A2 = "0000000121000024";
  private static final String A3 = "0000000121000032";

  @Mock private PublicationSyncUseCase publicationSync;

  private final JsonMapper jsonMapper = JsonMapper.builder().build();

  private static ConsumerRecord<String, String> record(String eventType, String value) {
    ConsumerRecord<String, String> record =
        new ConsumerRecord<>(PublicationEventListener.EVENTS_TOPIC, 0, 0L, "isbn9", value);
    if (eventType != null) {
      record
          .headers()
          .add(EventRecords.EVENT_TYPE_HEADER, eventType.getBytes(StandardCharsets.UTF_8));
    }
    return record;
  }

  @Test
  void appliesPublicationAuthorsChanged() {
    new PublicationEventListener(publicationSync, jsonMapper)
        .onMessage(
            record(
                "PublicationAuthorsChanged",
                """
                {"isbn":"isbn9","title":"Title9","description":"d","releaseDate":"2020-01-02","type":"book",
                 "addedIsnis":["%s","%s"],"removedIsnis":["%s"],"keptIsnis":["%s"],"futureField":true}\
                """
                    .formatted(A1, A2, A3, A3)));
    verify(publicationSync)
        .onPublicationAuthorsChanged(
            sameState(publication("isbn9", "Title9", "d", LocalDate.of(2020, 1, 2), "book")),
            eq(isnis(A1, A2)),
            eq(isnis(A3)),
            eq(isnis(A3)));
  }

  @Test
  void missingListsMeanNoChangeAndMissingDetailsAreNull() {
    // a message of the version before the details
    new PublicationEventListener(publicationSync, jsonMapper)
        .onMessage(
            record(
                "PublicationAuthorsChanged",
                "{\"isbn\":\"isbn9\",\"addedIsnis\":[\"" + A1 + "\"]}"));
    verify(publicationSync)
        .onPublicationAuthorsChanged(
            sameState(publication("isbn9", null)), eq(isnis(A1)), eq(Set.of()), eq(Set.of()));
  }

  @Test
  void ignoresOtherEventTypesAndTombstones() {
    PublicationEventListener listener = new PublicationEventListener(publicationSync, jsonMapper);
    listener.onMessage(record("AuthorPublicationsRejected", "{\"isni\":\"" + A1 + "\"}"));
    listener.onMessage(record(null, "{\"isbn\":\"isbn9\"}"));
    listener.onMessage(record("PublicationAuthorsChanged", null));
    verifyNoInteractions(publicationSync);
  }

  @Test
  void handlesTheRecordWithItsCoordinatesAsCorrelationId() {
    AtomicReference<String> correlationId = new AtomicReference<>();
    doAnswer(
            call -> {
              correlationId.set(MDC.get(CorrelationIdFilter.MDC_KEY));
              return null;
            })
        .when(publicationSync)
        .onPublicationAuthorsChanged(any(), any(), any(), any());
    AspectJProxyFactory factory =
        new AspectJProxyFactory(new PublicationEventListener(publicationSync, jsonMapper));
    factory.addAspect(new CorrelationIdAop());
    PublicationEventListener listener = factory.getProxy();

    listener.onMessage(record("PublicationAuthorsChanged", "{\"isbn\":\"isbn9\"}"));

    assertThat(correlationId.get()).isEqualTo(PublicationEventListener.EVENTS_TOPIC + "-0@0");
    assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
  }
}
