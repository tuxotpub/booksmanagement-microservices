package org.tuxotpub.booksmanager.author.adapter.outbound.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.apache.kafka.common.errors.TimeoutException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.support.TransactionOperations;

class OutboxRelayTest {

  private static final String A1 = "0000000121000016";

  private final ReplyOutboxJpaRepository replyOutboxRepository =
      mock(ReplyOutboxJpaRepository.class);

  @SuppressWarnings("unchecked")
  private final KafkaOperations<String, String> kafka = mock(KafkaOperations.class);

  private final OutboxRelay relay =
      new OutboxRelay(
          replyOutboxRepository,
          kafka,
          TransactionOperations.withoutTransaction(),
          Duration.ofSeconds(1));

  private final ReplyOutboxEventEntity confirmed =
      new ReplyOutboxEventEntity(
          "author",
          "isbn9",
          "PublicationAuthorsConfirmed",
          "{\"isbn\":\"isbn9\",\"confirmedIsnis\":[\"" + A1 + "\"]}");
  private final ReplyOutboxEventEntity rejected =
      new ReplyOutboxEventEntity(
          "author",
          "isbn8",
          "PublicationAuthorsRejected",
          "{\"isbn\":\"isbn8\",\"rejectedIsnis\":[\"" + A1 + "\"]}");

  private static CompletableFuture<SendResult<String, String>> acknowledged() {
    return CompletableFuture.completedFuture(null);
  }

  private static CompletableFuture<SendResult<String, String>> failed(Exception e) {
    return CompletableFuture.failedFuture(e);
  }

  @Test
  @SuppressWarnings("unchecked")
  void sendsInOrderToTheRepliesTopicAndDeletesEachAcknowledgedRow() {
    when(replyOutboxRepository.findFirstByOrderBySeqAsc())
        .thenReturn(Optional.of(confirmed), Optional.of(rejected), Optional.empty());
    when(kafka.send(any(ProducerRecord.class))).thenReturn(acknowledged());

    assertThat(relay.relayPending()).isEqualTo(2);

    ArgumentCaptor<ProducerRecord<String, String>> sent =
        ArgumentCaptor.forClass(ProducerRecord.class);
    InOrder inOrder = inOrder(kafka, replyOutboxRepository);
    inOrder.verify(kafka).send(sent.capture());
    inOrder.verify(replyOutboxRepository).deleteById(confirmed.getId());
    inOrder.verify(kafka).send(sent.capture());
    inOrder.verify(replyOutboxRepository).deleteById(rejected.getId());

    ProducerRecord<String, String> first = sent.getAllValues().getFirst();
    assertThat(first.topic()).isEqualTo("author.replies");
    assertThat(first.key())
        .isEqualTo("isbn9"); // the publication's ISBN: replies for it stay on one partition
    assertThat(first.value()).isEqualTo(confirmed.getPayload());
    assertThat(new String(first.headers().lastHeader("eventType").value(), StandardCharsets.UTF_8))
        .isEqualTo("PublicationAuthorsConfirmed");
    assertThat(sent.getAllValues().get(1).key()).isEqualTo("isbn8");
  }

  @Test
  @SuppressWarnings("unchecked")
  void stopsAtTheFirstUnacknowledgedRowSoTheOrderIsKept() {
    when(replyOutboxRepository.findFirstByOrderBySeqAsc())
        .thenReturn(Optional.of(confirmed), Optional.of(rejected), Optional.empty());
    when(kafka.send(any(ProducerRecord.class)))
        .thenReturn(failed(new TimeoutException("broker down")));

    assertThat(relay.relayPending()).isZero();

    verify(kafka, times(1)).send(any(ProducerRecord.class));
    verify(replyOutboxRepository, never()).deleteById(any());
  }

  @Test
  @SuppressWarnings("unchecked")
  void rowsThatCanNeverBeDeliveredAreDroppedSoTheyDontBlockTheOthers() {
    when(replyOutboxRepository.findFirstByOrderBySeqAsc())
        .thenReturn(Optional.of(confirmed), Optional.of(rejected), Optional.empty());
    when(kafka.send(any(ProducerRecord.class)))
        .thenReturn(failed(new RecordTooLargeException("too large")))
        .thenReturn(acknowledged());

    assertThat(relay.relayPending()).isEqualTo(2);

    verify(replyOutboxRepository).deleteById(confirmed.getId());
    verify(replyOutboxRepository).deleteById(rejected.getId());
  }
}
