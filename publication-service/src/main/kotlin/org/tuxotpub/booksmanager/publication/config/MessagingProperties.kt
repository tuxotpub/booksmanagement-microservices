package org.tuxotpub.booksmanager.publication.config

import jakarta.validation.Valid
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.PositiveOrZero
import java.time.Duration
import org.hibernate.validator.constraints.time.DurationMin
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.bind.DefaultValue
import org.springframework.validation.annotation.Validated

/**
 * `booksmanager.messaging.*`: error handling of the Kafka listeners ([KafkaErrorHandlingConfig]).
 *
 * @property retryInterval pause between two attempts of a failing record
 * @property maxRetries retries after the first attempt, then the record goes to the dead-letter topic
 * @property deadLetter the dead-letter topics `author.events.DLT` and `author.replies.DLT`
 */
@Validated
@ConfigurationProperties("booksmanager.messaging")
data class MessagingProperties(
    @field:DurationMin(millis = 0) @DefaultValue("1s") val retryInterval: Duration,
    @field:PositiveOrZero @DefaultValue("2") val maxRetries: Long,
    @field:Valid @DefaultValue val deadLetter: DeadLetter
) {
    /**
     * @property partitions partitions of the dead-letter topic: those of the source topic, so a key keeps its partition
     * @property replicas replication factor of the dead-letter topic
     */
    data class DeadLetter(
        @field:Positive @DefaultValue("6") val partitions: Int,
        @field:Positive @DefaultValue("3") val replicas: Int
    )
}
