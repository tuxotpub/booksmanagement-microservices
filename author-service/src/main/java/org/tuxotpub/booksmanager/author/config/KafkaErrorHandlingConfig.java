package org.tuxotpub.booksmanager.author.config;

import java.time.Duration;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.BackOff;
import org.springframework.util.backoff.FixedBackOff;
import org.tuxotpub.booksmanager.author.adapter.inbound.messaging.PublicationEventListener;
import tools.jackson.core.JacksonException;

/**
 * Error handling of the Kafka listeners: a record whose processing keeps failing is retried a few times
 * (consumer-side, blocking its partition meanwhile) and then published to the dead-letter topic {@code <topic>.DLT}
 * instead of being skipped. Unparsable payloads ({@link JacksonException}) go there at once, retrying cannot fix them.
 * The dead letter keeps key, value and headers ({@code eventType}) plus Spring's {@code kafka_dlt-*} headers
 * (original topic/partition/offset, exception, stack trace), so it can be inspected and replayed.
 * Boot wires this {@link org.springframework.kafka.listener.CommonErrorHandler} bean into the listener container
 * factory. The dead-letter topic is declared as a {@link NewTopic}: Boot's {@code KafkaAdmin} creates it at start-up if
 * it is missing (only with {@code spring.kafka.admin.auto-create=true}, i.e. the {@code postgres} profile; it never
 * shrinks an existing topic).
 */
@Configuration
public class KafkaErrorHandlingConfig {

    public static final String DEAD_LETTER_TOPIC_SUFFIX = ".DLT";

    @Bean
    public DefaultErrorHandler kafkaErrorHandler(
            KafkaOperations<?, ?> kafkaTemplate,
            @Value("${booksmanager.messaging.retry-interval:1s}") Duration retryInterval,
            @Value("${booksmanager.messaging.max-retries:2}") long maxRetries) {
        return deadLetterErrorHandler(kafkaTemplate, new FixedBackOff(retryInterval.toMillis(), maxRetries));
    }

    /** {@code publication.events.DLT}; same partition count as the source topic, so a key keeps the same partition number. */
    @Bean
    public NewTopic publicationEventsDeadLetterTopic(
            @Value("${booksmanager.messaging.dead-letter.partitions:3}") int partitions,
            @Value("${booksmanager.messaging.dead-letter.replicas:1}") int replicas) {
        return TopicBuilder.name(PublicationEventListener.TOPIC + DEAD_LETTER_TOPIC_SUFFIX)
                .partitions(partitions)
                .replicas(replicas)
                .build();
    }

    /** Dead-letter topic of a record: {@code <topic>.DLT}; partition -1 lets Kafka pick it by key (keeps per-key order). */
    public static TopicPartition deadLetterDestination(ConsumerRecord<?, ?> record) {
        return new TopicPartition(record.topic() + DEAD_LETTER_TOPIC_SUFFIX, -1);
    }

    public static DefaultErrorHandler deadLetterErrorHandler(KafkaOperations<?, ?> kafkaTemplate, BackOff backOff) {
        DefaultErrorHandler handler = new DefaultErrorHandler(
                new DeadLetterPublishingRecoverer(kafkaTemplate, (record, e) -> deadLetterDestination(record)), backOff);
        handler.addNotRetryableExceptions(JacksonException.class);
        return handler;
    }
}
