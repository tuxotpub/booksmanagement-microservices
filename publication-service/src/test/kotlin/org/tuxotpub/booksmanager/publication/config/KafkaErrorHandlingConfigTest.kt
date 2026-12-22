package org.tuxotpub.booksmanager.publication.config

import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.CompletableFuture
import org.apache.kafka.clients.consumer.Consumer
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.header.Headers
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.springframework.kafka.core.KafkaOperations
import org.springframework.kafka.listener.ListenerExecutionFailedException
import org.springframework.kafka.listener.MessageListenerContainer
import org.springframework.kafka.support.KafkaHeaders
import org.springframework.kafka.support.SendResult
import org.springframework.util.backoff.FixedBackOff
import org.tuxotpub.booksmanager.publication.adapter.inbound.messaging.AuthorEventListener
import org.tuxotpub.booksmanager.publication.adapter.inbound.messaging.EventRecords
import tools.jackson.core.JsonParser
import tools.jackson.core.exc.StreamReadException

class KafkaErrorHandlingConfigTest {

    private val kafkaTemplate: KafkaOperations<Any, Any> = mock()
    private val consumer: Consumer<*, *> = mock()
    private val container: MessageListenerContainer = mock()
    private val errorHandler =
        KafkaErrorHandlingConfig.deadLetterErrorHandler(kafkaTemplate, FixedBackOff(0, 2))

    private val record = ConsumerRecord<String, String>(
        AuthorEventListener.EVENTS_TOPIC,
        1,
        42L,
        "isni9",
        """{"isni":"isni9"}"""
    )

    @BeforeEach
    fun sendSucceeds() {
        record.headers().add(
            EventRecords.EVENT_TYPE_HEADER,
            "AuthorPublicationsChanged".toByteArray(StandardCharsets.UTF_8)
        )
        whenever(kafkaTemplate.send(any<ProducerRecord<Any, Any>>()))
            .thenReturn(CompletableFuture.completedFuture(mock<SendResult<Any, Any>>()))
    }

    private fun failed(cause: Exception) =
        ListenerExecutionFailedException("listener failed", cause)

    private fun deadLetter(): ProducerRecord<Any, Any> {
        val captor = argumentCaptor<ProducerRecord<Any, Any>>()
        verify(kafkaTemplate).send(captor.capture())
        return captor.firstValue
    }

    private fun header(headers: Headers, key: String) =
        String(headers.lastHeader(key).value(), StandardCharsets.UTF_8)

    @Test
    fun deadLetterTopicIsTheSourceTopicWithSuffix() {
        assertThat(KafkaErrorHandlingConfig.deadLetterDestination(record).topic())
            .isEqualTo("author.events.DLT")
        assertThat(KafkaErrorHandlingConfig.deadLetterDestination(record).partition()).isEqualTo(-1)
    }

    @Test
    fun deadLetterTopicsAreDeclaredForTheAuthorEventsAndReplies() {
        val properties = MessagingProperties(Duration.ZERO, 2, MessagingProperties.DeadLetter(6, 3))
        val topic = KafkaErrorHandlingConfig().authorEventsDeadLetterTopic(properties)
        assertThat(topic.name()).isEqualTo("author.events.DLT")
        assertThat(topic.numPartitions()).isEqualTo(6)
        assertThat(topic.replicationFactor()).isEqualTo(3.toShort())
        assertThat(KafkaErrorHandlingConfig().authorRepliesDeadLetterTopic(properties).name())
            .isEqualTo("author.replies.DLT")
    }

    @Test
    fun failingRecordIsRetriedThenDeadLettered() {
        val error = failed(IllegalStateException("database down"))

        assertThat(errorHandler.handleOne(error, record, consumer, container)).isFalse() // retry 1
        assertThat(errorHandler.handleOne(error, record, consumer, container)).isFalse() // retry 2
        verify(kafkaTemplate, never()).send(any<ProducerRecord<Any, Any>>())

        assertThat(errorHandler.handleOne(error, record, consumer, container)).isTrue() // recovered
        val deadLetter = deadLetter()
        assertThat(deadLetter.topic()).isEqualTo("author.events.DLT")
        assertThat(deadLetter.partition() as Int?).isNull() // Kafka picks the partition by key
        assertThat(deadLetter.key()).isEqualTo("isni9")
        assertThat(deadLetter.value()).isEqualTo("""{"isni":"isni9"}""")
        assertThat(header(deadLetter.headers(), EventRecords.EVENT_TYPE_HEADER))
            .isEqualTo("AuthorPublicationsChanged")
        assertThat(header(deadLetter.headers(), KafkaHeaders.DLT_ORIGINAL_TOPIC))
            .isEqualTo("author.events")
        assertThat(header(deadLetter.headers(), KafkaHeaders.DLT_EXCEPTION_MESSAGE))
            .contains("database down")
    }

    @Test
    fun unparsablePayloadIsDeadLetteredWithoutRetry() {
        val error = failed(StreamReadException(null as JsonParser?, "Unexpected character"))

        assertThat(errorHandler.handleOne(error, record, consumer, container)).isTrue()
        assertThat(deadLetter().topic()).isEqualTo("author.events.DLT")
    }
}
