package org.tuxotpub.booksmanager.publication.config

import org.apache.kafka.clients.admin.NewTopic
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.common.TopicPartition
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.TopicBuilder
import org.springframework.kafka.core.KafkaOperations
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.util.backoff.BackOff
import org.springframework.util.backoff.FixedBackOff
import org.tuxotpub.booksmanager.publication.adapter.inbound.messaging.AuthorEventListener
import org.tuxotpub.booksmanager.publication.adapter.inbound.messaging.AuthorReplyListener
import tools.jackson.core.JacksonException

/**
 * Error handling of the Kafka listeners: a record whose processing keeps failing is retried a few times
 * (consumer-side, blocking its partition meanwhile) and then published to the dead-letter topic `<topic>.DLT`
 * instead of being skipped. Unparsable payloads ([JacksonException]) go there at once, retrying cannot fix them.
 * The dead letter keeps key, value and headers (`eventType`) plus Spring's `kafka_dlt-*` headers
 * (original topic/partition/offset, exception, stack trace), so it can be inspected and replayed.
 * Boot wires this `CommonErrorHandler` bean into the listener container factory. The dead-letter topics are declared
 * as [NewTopic]s: Boot's `KafkaAdmin` creates them at start-up if they are missing (only with
 * `spring.kafka.admin.auto-create=true`; it never shrinks an existing topic).
 */
@Configuration
@EnableConfigurationProperties(MessagingProperties::class)
class KafkaErrorHandlingConfig {

    companion object {
        const val DEAD_LETTER_TOPIC_SUFFIX = ".DLT"

        /** Dead-letter topic of a record: `<topic>.DLT`; partition -1 lets Kafka pick it by key (keeps per-key order). */
        fun deadLetterDestination(record: ConsumerRecord<*, *>) =
            TopicPartition(record.topic() + DEAD_LETTER_TOPIC_SUFFIX, -1)

        fun deadLetterErrorHandler(kafkaTemplate: KafkaOperations<*, *>, backOff: BackOff) =
            DefaultErrorHandler(
                DeadLetterPublishingRecoverer(kafkaTemplate) { record, _ ->
                    deadLetterDestination(record)
                },
                backOff
            ).apply { addNotRetryableExceptions(JacksonException::class.java) }

        private fun deadLetterTopic(topic: String, properties: MessagingProperties): NewTopic =
            TopicBuilder.name(topic + DEAD_LETTER_TOPIC_SUFFIX)
                .partitions(properties.deadLetter.partitions)
                .replicas(properties.deadLetter.replicas)
                .build()
    }

    @Bean
    fun kafkaErrorHandler(kafkaTemplate: KafkaOperations<*, *>, properties: MessagingProperties) =
        deadLetterErrorHandler(
            kafkaTemplate,
            FixedBackOff(properties.retryInterval.toMillis(), properties.maxRetries)
        )

    /** `author.events.DLT`; same partition count as the source topic, so a key keeps the same partition number. */
    @Bean
    fun authorEventsDeadLetterTopic(properties: MessagingProperties) =
        deadLetterTopic(AuthorEventListener.EVENTS_TOPIC, properties)

    /** `author.replies.DLT`, like [authorEventsDeadLetterTopic]. */
    @Bean
    fun authorRepliesDeadLetterTopic(properties: MessagingProperties) =
        deadLetterTopic(AuthorReplyListener.REPLIES_TOPIC, properties)
}
