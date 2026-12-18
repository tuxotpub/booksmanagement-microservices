package org.tuxotpub.booksmanager.author.config;

import java.time.Duration;

import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * {@code booksmanager.outbox.relay.*}: the scheduled {@code OutboxRelay} ({@link OutboxRelayConfig}).
 *
 * @param enabled  whether the relay runs; read by {@link OutboxRelayConfig}'s condition (conditions are evaluated
 *                 before any properties bean exists), bound here for the metadata
 * @param interval pause between the end of one run and the start of the next
 */
@Validated
@ConfigurationProperties("booksmanager.outbox.relay")
public record OutboxRelayProperties(
        @DefaultValue("false") boolean enabled,
        @DurationMin(millis = 1) @DefaultValue("1s") Duration interval) {
}
