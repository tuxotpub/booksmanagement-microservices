package org.tuxotpub.booksmanager.author.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.kafka.core.KafkaOperations;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.OutboxRelay;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.ReplyOutboxJpaRepository;

class OutboxRelayConfigTest {

  private final ReplyOutboxJpaRepository replyOutboxRepository =
      mock(ReplyOutboxJpaRepository.class);

  private final ApplicationContextRunner context =
      new ApplicationContextRunner()
          .withUserConfiguration(OutboxRelayConfig.class)
          .withBean(ReplyOutboxJpaRepository.class, () -> replyOutboxRepository)
          .withBean(KafkaOperations.class, () -> mock(KafkaOperations.class))
          .withPropertyValues("booksmanager.outbox.relay.interval=10ms");

  @Test
  void runsTheRelayRepeatedlyIfEnabled() {
    context
        .withPropertyValues("booksmanager.outbox.relay.enabled=true")
        .run(
            started -> {
              assertThat(started).hasNotFailed();
              verify(replyOutboxRepository, timeout(5000).atLeast(2)).findFirstByOrderBySeqAsc();
            });
  }

  @Test
  void hasTheRelayButNoScheduleIfDisabled() {
    context
        .withPropertyValues("booksmanager.outbox.relay.enabled=false")
        .run(
            started ->
                assertThat(started)
                    .hasSingleBean(OutboxRelay.class)
                    .doesNotHaveBean(OutboxRelayConfig.Scheduling.class));
  }
}
