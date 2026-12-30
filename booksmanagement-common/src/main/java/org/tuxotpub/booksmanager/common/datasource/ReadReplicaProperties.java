package org.tuxotpub.booksmanager.common.datasource;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * {@code booksmanager.datasource.replica.*}: the read replica. Bound only while {@code
 * booksmanager.datasource.replica.enabled} is true; login and every other pool setting are those of
 * {@code spring.datasource.*}.
 *
 * @param url JDBC URL of the replica; naming the primary as second host makes it the fallback
 * @param maximumPoolSize connections to the replica per instance
 * @param maxLifetime how long a connection is kept, so also how long reads may stay on the primary
 *     after the replica is back (Hikari's minimum is 30s)
 */
@Validated
@ConfigurationProperties("booksmanager.datasource.replica")
public record ReadReplicaProperties(
    @NotBlank String url,
    @Positive @DefaultValue("10") int maximumPoolSize,
    @DurationMin(seconds = 30) @DefaultValue("5m") Duration maxLifetime) {}
