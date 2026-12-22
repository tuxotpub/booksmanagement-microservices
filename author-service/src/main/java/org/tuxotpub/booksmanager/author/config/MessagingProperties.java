package org.tuxotpub.booksmanager.author.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * {@code booksmanager.messaging.*}: error handling of the Kafka listeners ({@link
 * KafkaErrorHandlingConfig}).
 *
 * @param retryInterval pause between two attempts of a failing record
 * @param maxRetries retries after the first attempt, then the record goes to the dead-letter topic
 * @param deadLetter the dead-letter topics {@code publication.events.DLT} and {@code
 *     publication.replies.DLT}
 */
@Validated
@ConfigurationProperties("booksmanager.messaging")
public record MessagingProperties(
    @DurationMin(millis = 0) @DefaultValue("1s") Duration retryInterval,
    @PositiveOrZero @DefaultValue("2") long maxRetries,
    @Valid @DefaultValue DeadLetter deadLetter) {

  /**
   * Settings of the dead-letter topics.
   *
   * @param partitions partitions of the dead-letter topic: those of the source topic, so a key
   *     keeps its partition
   * @param replicas replication factor of the dead-letter topic
   */
  public record DeadLetter(
      @Positive @DefaultValue("6") int partitions, @Positive @DefaultValue("3") int replicas) {}
}
