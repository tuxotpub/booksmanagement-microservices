package org.tuxotpub.booksmanager.publication.adapter.outbound.messaging

import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.CompletableFuture
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.errors.RecordTooLargeException
import org.apache.kafka.common.errors.TimeoutException
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.springframework.kafka.core.KafkaOperations
import org.springframework.kafka.support.SendResult
import org.springframework.transaction.support.TransactionOperations

class OutboxRelayTest {

    private companion object {
        const val A1 = "0000000121000016"
        const val A2 = "0000000121000024"
    }

    private val replyOutboxRepository: ReplyOutboxJpaRepository = mock()
    private val kafka: KafkaOperations<String, String> = mock()
    private val relay = OutboxRelay(
        replyOutboxRepository,
        kafka,
        TransactionOperations.withoutTransaction(),
        Duration.ofSeconds(1)
    )

    private val confirmed = ReplyOutboxEventEntity(
        "publication",
        A1,
        "AuthorPublicationsConfirmed",
        """{"isni":"$A1","confirmedIsbns":["isbn1"],"publications":[]}"""
    )
    private val rejected = ReplyOutboxEventEntity(
        "publication",
        A2,
        "AuthorPublicationsRejected",
        """{"isni":"$A2","rejectedIsbns":["isbn404"]}"""
    )

    private fun acknowledged() = CompletableFuture.completedFuture<SendResult<String, String>>(null)

    private fun failed(e: Exception) = CompletableFuture.failedFuture<SendResult<String, String>>(e)

    @Test
    fun sendsInOrderToTheRepliesTopicAndDeletesEachAcknowledgedRow() {
        whenever(replyOutboxRepository.findFirstByOrderBySeqAsc())
            .thenReturn(confirmed, rejected, null)
        whenever(kafka.send(any<ProducerRecord<String, String>>())).thenReturn(acknowledged())

        assertThat(relay.relayPending()).isEqualTo(2)

        val sent = argumentCaptor<ProducerRecord<String, String>>()
        inOrder(kafka, replyOutboxRepository) {
            verify(kafka).send(sent.capture())
            verify(replyOutboxRepository).deleteById(confirmed.id)
            verify(kafka).send(sent.capture())
            verify(replyOutboxRepository).deleteById(rejected.id)
        }
        val first = sent.allValues.first()
        assertThat(first.topic()).isEqualTo("publication.replies")
        // the author's ISNI: replies for it stay on one partition
        assertThat(first.key()).isEqualTo(A1)
        assertThat(first.value()).isEqualTo(confirmed.payload)
        assertThat(String(first.headers().lastHeader("eventType").value(), StandardCharsets.UTF_8))
            .isEqualTo("AuthorPublicationsConfirmed")
        assertThat(sent.allValues[1].key()).isEqualTo(A2)
    }

    @Test
    fun stopsAtTheFirstUnacknowledgedRowSoTheOrderIsKept() {
        whenever(replyOutboxRepository.findFirstByOrderBySeqAsc())
            .thenReturn(confirmed, rejected, null)
        whenever(kafka.send(any<ProducerRecord<String, String>>()))
            .thenReturn(failed(TimeoutException("broker down")))

        assertThat(relay.relayPending()).isZero()

        verify(kafka, times(1)).send(any<ProducerRecord<String, String>>())
        verify(replyOutboxRepository, never()).deleteById(any())
    }

    @Test
    fun rowsThatCanNeverBeDeliveredAreDroppedSoTheyDontBlockTheOthers() {
        whenever(replyOutboxRepository.findFirstByOrderBySeqAsc())
            .thenReturn(confirmed, rejected, null)
        whenever(kafka.send(any<ProducerRecord<String, String>>()))
            .thenReturn(failed(RecordTooLargeException("too large")))
            .thenReturn(acknowledged())

        assertThat(relay.relayPending()).isEqualTo(2)

        verify(replyOutboxRepository).deleteById(confirmed.id)
        verify(replyOutboxRepository).deleteById(rejected.id)
    }
}
