package org.tuxotpub.booksmanager.publication.config

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.core.KafkaOperations
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.SchedulingConfigurer
import org.springframework.scheduling.config.ScheduledTaskRegistrar
import org.springframework.transaction.support.TransactionOperations
import org.tuxotpub.booksmanager.publication.adapter.outbound.messaging.OutboxRelay
import org.tuxotpub.booksmanager.publication.adapter.outbound.messaging.ReplyOutboxJpaRepository

/**
 * The [OutboxRelay] of the saga reply outbox (Kafka producer = Boot's `KafkaTemplate`, waiting up to
 * [OutboxRelayProperties.sendTimeout] per record), and its schedule ([Scheduling]).
 */
@Configuration
@EnableConfigurationProperties(OutboxRelayProperties::class)
class OutboxRelayConfig {

    @Bean
    fun outboxRelay(
        replyOutboxRepository: ReplyOutboxJpaRepository,
        kafkaTemplate: KafkaOperations<String, String>,
        transactionTemplate: TransactionOperations,
        properties: OutboxRelayProperties
    ) = OutboxRelay(
        replyOutboxRepository,
        kafkaTemplate,
        transactionTemplate,
        properties.sendTimeout
    )

    /**
     * Runs the [OutboxRelay] every [OutboxRelayProperties.interval] (pause between the end of one run and the start of
     * the next), if `booksmanager.outbox.relay.enabled`: on in every environment (dev, stage, prod), off in the test
     * profile (no Kafka; the tests call the relay directly). The condition reads the property itself: conditions are
     * evaluated before the [OutboxRelayProperties] bean exists.
     */
    @Configuration
    @EnableScheduling
    @ConditionalOnBooleanProperty("booksmanager.outbox.relay.enabled")
    class Scheduling(
        private val relay: OutboxRelay,
        private val properties: OutboxRelayProperties
    ) : SchedulingConfigurer {

        override fun configureTasks(registrar: ScheduledTaskRegistrar) {
            registrar.addFixedDelayTask({ relay.relayPending() }, properties.interval)
        }
    }
}
