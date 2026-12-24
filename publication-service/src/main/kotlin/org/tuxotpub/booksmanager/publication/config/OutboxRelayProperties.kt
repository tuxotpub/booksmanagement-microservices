package org.tuxotpub.booksmanager.publication.config

import java.time.Duration
import org.hibernate.validator.constraints.time.DurationMin
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.bind.DefaultValue
import org.springframework.validation.annotation.Validated

/**
 * `booksmanager.outbox.relay.*`: the scheduled `OutboxRelay` of the saga reply outbox ([OutboxRelayConfig]).
 *
 * @property enabled whether the relay runs; read by [OutboxRelayConfig.Scheduling]'s condition (conditions are
 *   evaluated before any properties bean exists), bound here for the metadata
 * @property interval pause between the end of one run and the start of the next; read by
 *   [OutboxRelayConfig.Scheduling]'s `@Scheduled`, bound here for validation
 * @property sendTimeout how long a send waits for Kafka's acknowledgement before the run stops (the row stays)
 */
@Validated
@ConfigurationProperties("booksmanager.outbox.relay")
data class OutboxRelayProperties(
    @DefaultValue("false") val enabled: Boolean,
    @field:DurationMin(millis = 1) @DefaultValue("1s") val interval: Duration,
    @field:DurationMin(millis = 1) @DefaultValue("10s") val sendTimeout: Duration
)
