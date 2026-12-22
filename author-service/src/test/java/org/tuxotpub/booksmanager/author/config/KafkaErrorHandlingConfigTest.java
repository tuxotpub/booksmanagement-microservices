package org.tuxotpub.booksmanager.author.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Headers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.ListenerExecutionFailedException;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.kafka.support.SendResult;
import org.springframework.util.backoff.FixedBackOff;
import org.tuxotpub.booksmanager.author.adapter.inbound.messaging.EventRecords;
import org.tuxotpub.booksmanager.author.adapter.inbound.messaging.PublicationEventListener;
import tools.jackson.core.JsonParser;
import tools.jackson.core.exc.StreamReadException;

class KafkaErrorHandlingConfigTest {

  @SuppressWarnings("unchecked")
  private final KafkaOperations<Object, Object> kafkaTemplate = mock(KafkaOperations.class);

  private final Consumer<?, ?> consumer = mock(Consumer.class);
  private final MessageListenerContainer container = mock(MessageListenerContainer.class);
  private final DefaultErrorHandler errorHandler =
      KafkaErrorHandlingConfig.deadLetterErrorHandler(kafkaTemplate, new FixedBackOff(0, 2));

  private final ConsumerRecord<String, String> record =
      new ConsumerRecord<>(
          PublicationEventListener.EVENTS_TOPIC, 1, 42L, "isbn9", "{\"isbn\":\"isbn9\"}");

  @BeforeEach
  @SuppressWarnings("unchecked")
  void sendSucceeds() {
    record
        .headers()
        .add(
            EventRecords.EVENT_TYPE_HEADER,
            "PublicationAuthorsChanged".getBytes(StandardCharsets.UTF_8));
    SendResult<Object, Object> result = mock(SendResult.class);
    when(kafkaTemplate.send(any(ProducerRecord.class)))
        .thenReturn(CompletableFuture.completedFuture(result));
  }

  private static ListenerExecutionFailedException failed(Exception cause) {
    return new ListenerExecutionFailedException("listener failed", cause);
  }

  @SuppressWarnings("unchecked")
  private ProducerRecord<Object, Object> deadLetter() {
    ArgumentCaptor<ProducerRecord<Object, Object>> captor =
        ArgumentCaptor.forClass(ProducerRecord.class);
    verify(kafkaTemplate).send(captor.capture());
    return captor.getValue();
  }

  private static String header(Headers headers, String key) {
    return new String(headers.lastHeader(key).value(), StandardCharsets.UTF_8);
  }

  @Test
  void deadLetterTopicIsTheSourceTopicWithSuffix() {
    assertThat(KafkaErrorHandlingConfig.deadLetterDestination(record).topic())
        .isEqualTo("publication.events.DLT");
    assertThat(KafkaErrorHandlingConfig.deadLetterDestination(record).partition()).isEqualTo(-1);
  }

  @Test
  void deadLetterTopicsAreDeclaredForThePublicationEventsAndReplies() {
    MessagingProperties properties =
        new MessagingProperties(Duration.ZERO, 2, new MessagingProperties.DeadLetter(6, 3));
    NewTopic topic = new KafkaErrorHandlingConfig().publicationEventsDeadLetterTopic(properties);
    assertThat(topic.name()).isEqualTo("publication.events.DLT");
    assertThat(topic.numPartitions()).isEqualTo(6);
    assertThat(topic.replicationFactor()).isEqualTo((short) 3);
    assertThat(new KafkaErrorHandlingConfig().publicationRepliesDeadLetterTopic(properties).name())
        .isEqualTo("publication.replies.DLT");
  }

  @Test
  @SuppressWarnings("unchecked")
  void failingRecordIsRetriedThenDeadLettered() {
    ListenerExecutionFailedException error = failed(new IllegalStateException("database down"));

    assertThat(errorHandler.handleOne(error, record, consumer, container)).isFalse(); // retry 1
    assertThat(errorHandler.handleOne(error, record, consumer, container)).isFalse(); // retry 2
    verify(kafkaTemplate, never()).send(any(ProducerRecord.class));

    assertThat(errorHandler.handleOne(error, record, consumer, container)).isTrue(); // recovered
    ProducerRecord<Object, Object> deadLetter = deadLetter();
    assertThat(deadLetter.topic()).isEqualTo("publication.events.DLT");
    assertThat(deadLetter.partition()).isNull(); // Kafka picks the partition by key
    assertThat(deadLetter.key()).isEqualTo("isbn9");
    assertThat(deadLetter.value()).isEqualTo("{\"isbn\":\"isbn9\"}");
    Headers headers = deadLetter.headers();
    assertThat(header(headers, EventRecords.EVENT_TYPE_HEADER))
        .isEqualTo("PublicationAuthorsChanged");
    assertThat(header(headers, KafkaHeaders.DLT_ORIGINAL_TOPIC)).isEqualTo("publication.events");
    assertThat(header(headers, KafkaHeaders.DLT_EXCEPTION_MESSAGE)).contains("database down");
  }

  @Test
  void unparsablePayloadIsDeadLetteredWithoutRetry() {
    ListenerExecutionFailedException error =
        failed(new StreamReadException((JsonParser) null, "Unexpected character"));

    assertThat(errorHandler.handleOne(error, record, consumer, container)).isTrue();
    assertThat(deadLetter().topic()).isEqualTo("publication.events.DLT");
  }
}
