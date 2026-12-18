package org.tuxotpub.booksmanager.author.config;

import java.time.Duration;

import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * {@code booksmanager.grpc.publication.*}: the gRPC client of publication-service ({@link PublicationGrpcClientConfig}).
 * The channel itself is {@code spring.grpc.client.channel.publication-service.*}, retry and circuit breaker are
 * {@code resilience4j.*.instances.publication-service.*}.
 *
 * @param deadline deadline of each attempt
 */
@Validated
@ConfigurationProperties("booksmanager.grpc.publication")
public record PublicationGrpcProperties(@DurationMin(millis = 1) @DefaultValue("2s") Duration deadline) {
}
