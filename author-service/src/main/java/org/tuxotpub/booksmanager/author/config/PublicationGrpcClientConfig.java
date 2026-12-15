package org.tuxotpub.booksmanager.author.config;

import static org.tuxotpub.booksmanager.author.adapter.outbound.messaging.PublicationGrpcClient.CIRCUIT_BREAKER;

import java.time.Duration;
import java.util.Set;

import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JCircuitBreakerFactory;
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory;
import org.springframework.cloud.client.circuitbreaker.Customizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.grpc.client.GrpcChannelFactory;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.PublicationGrpcClient;
import org.tuxotpub.booksmanager.grpc.publication.v1.AuthorSyncGrpc;

/**
 * The resilient gRPC client of publication-service ({@link PublicationGrpcClient}):
 *
 * <ul>
 *   <li>channel {@code publication-service} ({@code spring.grpc.client.channel.publication-service.*}, target from
 *       {@code PUBLICATION_GRPC_TARGET}), plaintext on the internal network;</li>
 *   <li>circuit breaker {@code CIRCUIT_BREAKER} of Spring Cloud CircuitBreaker's Resilience4j factory: opens when at
 *       least {@code failure-rate-threshold} % of the last {@code sliding-window-size} calls (and at least
 *       {@code minimum-number-of-calls}) failed on publication-service's side ({@link #isServerFailure}), stays open
 *       for {@code wait-duration-in-open-state} (calls fail at once), then lets
 *       {@code permitted-calls-in-half-open-state} trial calls through to decide between closing and opening again.
 *       Its thread pool and time limiter are off ({@code spring.cloud.circuitbreaker.resilience4j.disable-thread-pool},
 *       {@code disable-time-limiter-map}): calls stay on the caller's thread and each attempt has a gRPC deadline
 *       instead (otherwise failures would reach the failure predicate wrapped in an {@code ExecutionException});</li>
 *   <li>retry ({@link RetryTemplate}, Spring Framework core retry): transient failures
 *       ({@link PublicationGrpcClient#isTransient}) are retried up to {@code max-retries} times, after {@code delay},
 *       growing by {@code multiplier} up to {@code max-delay}.</li>
 * </ul>
 *
 * <p>Properties under {@code booksmanager.grpc.publication} (see application.properties).
 */
@Slf4j
@Configuration
public class PublicationGrpcClientConfig {

    /** Name of the channel in {@code spring.grpc.client.channel.*}. */
    public static final String CHANNEL = "publication-service";

    private static final Set<Status.Code> SERVER_FAILURES = Set.of(
            Status.Code.UNAVAILABLE, Status.Code.DEADLINE_EXCEEDED, Status.Code.RESOURCE_EXHAUSTED,
            Status.Code.INTERNAL, Status.Code.UNKNOWN, Status.Code.UNIMPLEMENTED);

    @Bean
    public AuthorSyncGrpc.AuthorSyncBlockingStub authorSyncStub(GrpcChannelFactory channels) {
        return AuthorSyncGrpc.newBlockingStub(channels.createChannel(CHANNEL));
    }

    @Bean
    public PublicationGrpcClient publicationGrpcClient(
            AuthorSyncGrpc.AuthorSyncBlockingStub authorSyncStub,
            CircuitBreakerFactory<?, ?> circuitBreakers,
            @Value("${booksmanager.grpc.publication.deadline:2s}") Duration deadline,
            @Value("${booksmanager.grpc.publication.retry.max-retries:3}") long maxRetries,
            @Value("${booksmanager.grpc.publication.retry.delay:200ms}") Duration delay,
            @Value("${booksmanager.grpc.publication.retry.multiplier:2}") double multiplier,
            @Value("${booksmanager.grpc.publication.retry.max-delay:2s}") Duration maxDelay) {
        return new PublicationGrpcClient(
                authorSyncStub,
                circuitBreakers,
                new RetryTemplate(publicationRetryPolicy(maxRetries, delay, multiplier, maxDelay)),
                deadline);
    }

    @Bean
    public Customizer<Resilience4JCircuitBreakerFactory> publicationCircuitBreakerCustomizer(
            @Value("${booksmanager.grpc.publication.circuit-breaker.sliding-window-size:10}") int slidingWindowSize,
            @Value("${booksmanager.grpc.publication.circuit-breaker.minimum-number-of-calls:5}") int minimumNumberOfCalls,
            @Value("${booksmanager.grpc.publication.circuit-breaker.failure-rate-threshold:50}") float failureRateThreshold,
            @Value("${booksmanager.grpc.publication.circuit-breaker.wait-duration-in-open-state:10s}") Duration waitDurationInOpenState,
            @Value("${booksmanager.grpc.publication.circuit-breaker.permitted-calls-in-half-open-state:2}") int permittedCallsInHalfOpenState) {
        return factory -> {
            CircuitBreakerConfig config = publicationCircuitBreakerConfig(
                    slidingWindowSize, minimumNumberOfCalls, failureRateThreshold, waitDurationInOpenState,
                    permittedCallsInHalfOpenState);
            factory.configure(builder -> builder.circuitBreakerConfig(config), CIRCUIT_BREAKER);
            factory.addCircuitBreakerCustomizer(
                    circuitBreaker -> circuitBreaker.getEventPublisher().onStateTransition(event ->
                            log.warn("Circuit breaker {}: {}", event.getCircuitBreakerName(), event.getStateTransition())),
                    CIRCUIT_BREAKER);
        };
    }

    /** See {@link PublicationGrpcClientConfig}. */
    public static CircuitBreakerConfig publicationCircuitBreakerConfig(
            int slidingWindowSize,
            int minimumNumberOfCalls,
            float failureRateThreshold,
            Duration waitDurationInOpenState,
            int permittedCallsInHalfOpenState) {
        return CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(slidingWindowSize)
                .minimumNumberOfCalls(minimumNumberOfCalls)
                .failureRateThreshold(failureRateThreshold)
                .waitDurationInOpenState(waitDurationInOpenState)
                .permittedNumberOfCallsInHalfOpenState(permittedCallsInHalfOpenState)
                .recordException(PublicationGrpcClientConfig::isServerFailure)
                .build();
    }

    /** See {@link PublicationGrpcClientConfig}. */
    public static RetryPolicy publicationRetryPolicy(long maxRetries, Duration delay, double multiplier, Duration maxDelay) {
        return RetryPolicy.builder()
                .maxRetries(maxRetries)
                .delay(delay)
                .multiplier(multiplier)
                .maxDelay(maxDelay)
                .predicate(PublicationGrpcClient::isTransient)
                .build();
    }

    /**
     * Counts against publication-service's health (circuit breaker): it is unreachable, too slow or failing. Not the
     * answers of a healthy server ({@code INVALID_ARGUMENT}, {@code ABORTED} for a concurrent update, ...).
     */
    public static boolean isServerFailure(Throwable e) {
        return e instanceof StatusRuntimeException s && SERVER_FAILURES.contains(s.getStatus().getCode());
    }
}
