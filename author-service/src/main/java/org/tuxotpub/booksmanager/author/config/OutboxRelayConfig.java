package org.tuxotpub.booksmanager.author.config;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.OutboxRelay;

/**
 * Runs the {@link OutboxRelay} every {@link OutboxRelayProperties#interval()} (pause between the end of one run and
 * the start of the next), if {@code booksmanager.outbox.relay.enabled}: on in every environment (dev, stage, prod), off
 * in the test profile (no publication-service; the tests call the relay directly). The condition reads the property
 * itself: conditions are evaluated before the {@link OutboxRelayProperties} bean exists.
 */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(OutboxRelayProperties.class)
@ConditionalOnBooleanProperty("booksmanager.outbox.relay.enabled")
@RequiredArgsConstructor
public class OutboxRelayConfig implements SchedulingConfigurer {

    private final OutboxRelay relay;
    private final OutboxRelayProperties properties;

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        registrar.addFixedDelayTask(relay::relayPending, properties.interval());
    }
}
