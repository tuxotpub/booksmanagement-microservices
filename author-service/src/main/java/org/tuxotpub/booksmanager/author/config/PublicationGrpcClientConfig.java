package org.tuxotpub.booksmanager.author.config;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.core.registry.EntryAddedEvent;
import io.github.resilience4j.core.registry.EntryRemovedEvent;
import io.github.resilience4j.core.registry.EntryReplacedEvent;
import io.github.resilience4j.core.registry.RegistryEventConsumer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.client.GrpcChannelFactory;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.PublicationGrpcClient;
import org.tuxotpub.booksmanager.grpc.publication.v1.AuthorSyncGrpc;

/**
 * The resilient gRPC client of publication-service ({@link PublicationGrpcClient}):
 *
 * <ul>
 *   <li>channel {@code publication-service} ({@code spring.grpc.client.channel.publication-service.*}, target from
 *       {@code PUBLICATION_GRPC_TARGET}), plaintext on the internal network, with a deadline per attempt
 *       ({@link PublicationGrpcProperties#deadline()});</li>
 *   <li>retry and circuit breaker: Resilience4j's annotations on the client ({@code @Retry}, {@code @CircuitBreaker}),
 *       applied by resilience4j-spring-boot4's aspects and configured by its properties
 *       ({@code resilience4j.retry.instances.publication-service.*},
 *       {@code resilience4j.circuitbreaker.instances.publication-service.*}, see application.properties). No time
 *       limiter: calls stay on the caller's thread and the gRPC deadline is the timeout;</li>
 *   <li>circuit breaker state transitions are logged at WARN ({@link #circuitBreakerTransitionLogger}).</li>
 * </ul>
 */
@Slf4j
@Configuration
@EnableConfigurationProperties(PublicationGrpcProperties.class)
public class PublicationGrpcClientConfig {

    /** Name of the channel in {@code spring.grpc.client.channel.*}. */
    public static final String CHANNEL = "publication-service";

    @Bean
    public AuthorSyncGrpc.AuthorSyncBlockingStub authorSyncStub(GrpcChannelFactory channels) {
        return AuthorSyncGrpc.newBlockingStub(channels.createChannel(CHANNEL));
    }

    @Bean
    public PublicationGrpcClient publicationGrpcClient(
            AuthorSyncGrpc.AuthorSyncBlockingStub authorSyncStub, PublicationGrpcProperties properties) {
        return new PublicationGrpcClient(authorSyncStub, properties.deadline());
    }

    /** Picked up by Resilience4j's {@code CircuitBreakerRegistry}: logs every circuit breaker's state transitions. */
    @Bean
    public RegistryEventConsumer<CircuitBreaker> circuitBreakerTransitionLogger() {
        return new RegistryEventConsumer<>() {
            @Override
            public void onEntryAddedEvent(EntryAddedEvent<CircuitBreaker> event) {
                logTransitions(event.getAddedEntry());
            }

            @Override
            public void onEntryRemovedEvent(EntryRemovedEvent<CircuitBreaker> event) {
                // nothing to undo: the removed circuit breaker takes its event consumers along
            }

            @Override
            public void onEntryReplacedEvent(EntryReplacedEvent<CircuitBreaker> event) {
                logTransitions(event.getNewEntry());
            }
        };
    }

    private static void logTransitions(CircuitBreaker circuitBreaker) {
        circuitBreaker.getEventPublisher().onStateTransition(transition ->
                log.warn("Circuit breaker {}: {}", transition.getCircuitBreakerName(), transition.getStateTransition()));
    }
}
