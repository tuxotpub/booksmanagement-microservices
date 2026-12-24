package org.tuxotpub.booksmanager.publication.config

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.core.KafkaOperations
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.tuxotpub.booksmanager.publication.adapter.outbound.messaging.OutboxRelay
import org.tuxotpub.booksmanager.publication.adapter.outbound.messaging.OutboxRowDelivery
import org.tuxotpub.booksmanager.publication.adapter.outbound.messaging.OutboxRowSender
import org.tuxotpub.booksmanager.publication.adapter.outbound.messaging.ReplyOutboxJpaRepository

/**
 * The [OutboxRelay] of the saga reply outbox (Kafka producer = Boot's `KafkaTemplate`, waiting up to
 * [OutboxRelayProperties.sendTimeout] per record), and its schedule ([Scheduling]).
 */
@Configuration
@EnableConfigurationProperties(OutboxRelayProperties::class)
class OutboxRelayConfig {

    /** Delivers a locked row to Kafka. */
    @Bean
    fun outboxRowDelivery(
        replyOutboxRepository: ReplyOutboxJpaRepository,
        kafkaTemplate: KafkaOperations<String, String>,
        properties: OutboxRelayProperties
    ) = OutboxRowDelivery(replyOutboxRepository, kafkaTemplate, properties.sendTimeout)

    /** Sends one row per transaction. */
    @Bean
    fun outboxRowSender(
        replyOutboxRepository: ReplyOutboxJpaRepository,
        outboxRowDelivery: OutboxRowDelivery
    ) = OutboxRowSender(replyOutboxRepository, outboxRowDelivery)

    /** The relay that sends the reply outbox to Kafka. */
    @Bean
    fun outboxRelay(outboxRowSender: OutboxRowSender) = OutboxRelay(outboxRowSender)

    /**
     * Runs the [OutboxRelay] every [OutboxRelayProperties.interval] (pause between the end of one run and the start of
     * the next), if `booksmanager.outbox.relay.enabled`: on in every environment (dev, stage, prod), off in the test
     * profile (no Kafka; the tests call the relay directly). The condition and `@Scheduled` read their
     * property from the environment, not from the [OutboxRelayProperties] bean.
     */
    @Configuration
    @EnableScheduling
    @ConditionalOnBooleanProperty("booksmanager.outbox.relay.enabled")
    class Scheduling(private val relay: OutboxRelay) {

        /** One run of the relay. */
        @Scheduled(fixedDelayString = "\${booksmanager.outbox.relay.interval}")
        fun relayPending() {
            relay.relayPending()
        }
    }
}
