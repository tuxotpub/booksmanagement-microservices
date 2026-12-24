package org.tuxotpub.booksmanager.author.adapter.inbound.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.tuxotpub.booksmanager.author.domain.TestPublications.isbns;
import static org.tuxotpub.booksmanager.author.domain.TestPublications.publication;
import static org.tuxotpub.booksmanager.author.domain.TestPublications.sameStates;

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
import org.tuxotpub.booksmanager.author.domain.Isni;
import org.tuxotpub.booksmanager.common.aop.CorrelationIdAop;
import org.tuxotpub.booksmanager.common.logging.CorrelationIdFilter;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class PublicationReplyListenerTest {

  private static final String A1 = "0000000121000016";

  @Mock private PublicationSyncUseCase publicationSync;

  private final JsonMapper jsonMapper = JsonMapper.builder().build();

  private static ConsumerRecord<String, String> record(String eventType, String value) {
    ConsumerRecord<String, String> record =
        new ConsumerRecord<>(PublicationReplyListener.REPLIES_TOPIC, 0, 0L, A1, value);
    if (eventType != null) {
      record
          .headers()
          .add(EventRecords.EVENT_TYPE_HEADER, eventType.getBytes(StandardCharsets.UTF_8));
    }
    return record;
  }

  @Test
  void appliesAuthorPublicationsConfirmedWithThePublicationsDetails() {
    new PublicationReplyListener(publicationSync, jsonMapper)
        .onMessage(
            record(
                "AuthorPublicationsConfirmed",
                """
                {"isni":"%s","confirmedIsbns":["isbn1","isbn2"],
                 "publications":[{"isbn":"isbn1","title":"Title1","description":null,"releaseDate":"2020-01-02","type":"book"}],
                 "futureField":true}\
                """
                    .formatted(A1)));
    verify(publicationSync)
        .onAuthorPublicationsConfirmed(
            eq(new Isni(A1)),
            sameStates(
                publication("isbn1", "Title1", null, LocalDate.of(2020, 1, 2), "book"),
                publication("isbn2", null)));
  }

  @Test
  void appliesAuthorPublicationsRejected() {
    new PublicationReplyListener(publicationSync, jsonMapper)
        .onMessage(
            record(
                "AuthorPublicationsRejected",
                "{\"isni\":\"" + A1 + "\",\"rejectedIsbns\":[\"isbn404\"]}"));
    verify(publicationSync).onAuthorPublicationsRejected(new Isni(A1), isbns("isbn404"));
  }

  @Test
  void confirmedPublicationsWithoutDetailsStandForThemselves() {
    new PublicationReplyListener(publicationSync, jsonMapper)
        .onMessage(
            record(
                "AuthorPublicationsConfirmed",
                "{\"isni\":\"" + A1 + "\",\"confirmedIsbns\":[\"isbn1\"]}"));
    verify(publicationSync)
        .onAuthorPublicationsConfirmed(eq(new Isni(A1)), sameStates(publication("isbn1", null)));
  }

  @Test
  void missingDetailFieldsOfConfirmedPublicationsAreNull() {
    new PublicationReplyListener(publicationSync, jsonMapper)
        .onMessage(
            record(
                "AuthorPublicationsConfirmed",
                "{\"isni\":\"" + A1 + "\",\"publications\":[{\"isbn\":\"isbn1\"}]}"));
    verify(publicationSync)
        .onAuthorPublicationsConfirmed(eq(new Isni(A1)), sameStates(publication("isbn1", null)));
  }

  @Test
  void missingRejectedListMeansNoRejection() {
    new PublicationReplyListener(publicationSync, jsonMapper)
        .onMessage(record("AuthorPublicationsRejected", "{\"isni\":\"" + A1 + "\"}"));
    verify(publicationSync).onAuthorPublicationsRejected(new Isni(A1), Set.of());
  }

  @Test
  void ignoresOtherEventTypesAndTombstones() {
    PublicationReplyListener listener = new PublicationReplyListener(publicationSync, jsonMapper);
    listener.onMessage(record("PublicationAuthorsChanged", "{\"isbn\":\"isbn9\"}"));
    listener.onMessage(record(null, "{\"isbn\":\"isbn9\"}"));
    listener.onMessage(record("AuthorPublicationsConfirmed", null));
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
        .onAuthorPublicationsRejected(any(), any());
    AspectJProxyFactory factory =
        new AspectJProxyFactory(new PublicationReplyListener(publicationSync, jsonMapper));
    factory.addAspect(new CorrelationIdAop());
    PublicationReplyListener listener = factory.getProxy();

    listener.onMessage(record("AuthorPublicationsRejected", "{\"isni\":\"0000000121000016\"}"));

    assertThat(correlationId.get()).isEqualTo(PublicationReplyListener.REPLIES_TOPIC + "-0@0");
    assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
  }
}
