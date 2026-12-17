package org.tuxotpub.booksmanager.author.config;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.OutboxRelay;

/**
 * Runs the {@link OutboxRelay} every {@code booksmanager.outbox.relay.interval} (pause between the end of one run and
 * the start of the next), if {@code booksmanager.outbox.relay.enabled}: on in every environment (dev, stage, prod), off
 * in the test profile (no publication-service; the tests call the relay directly).
 */
@Configuration
@EnableScheduling
@ConditionalOnBooleanProperty("booksmanager.outbox.relay.enabled")
@RequiredArgsConstructor
public class OutboxRelayConfig {

    private final OutboxRelay relay;

    @Scheduled(fixedDelayString = "${booksmanager.outbox.relay.interval:1s}")
    public void relayOutbox() {
        relay.relayPending();
    }
}
