package org.tuxotpub.booksmanager.publication.config

import java.util.function.Supplier
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.Mockito.timeout
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.kafka.core.KafkaOperations
import org.tuxotpub.booksmanager.publication.adapter.outbound.messaging.OutboxRelay
import org.tuxotpub.booksmanager.publication.adapter.outbound.messaging.ReplyOutboxJpaRepository

class OutboxRelayConfigTest {

    private val replyOutboxRepository: ReplyOutboxJpaRepository = mock()

    private val context = ApplicationContextRunner()
        .withUserConfiguration(OutboxRelayConfig::class.java)
        .withBean(ReplyOutboxJpaRepository::class.java, Supplier { replyOutboxRepository })
        .withBean(KafkaOperations::class.java, Supplier { mock<KafkaOperations<String, String>>() })
        .withPropertyValues("booksmanager.outbox.relay.interval=10ms")

    @Test
    fun runsTheRelayRepeatedlyIfEnabled() {
        context.withPropertyValues("booksmanager.outbox.relay.enabled=true").run { started ->
            assertThat(started.startupFailure).isNull()
            verify(replyOutboxRepository, timeout(5000).atLeast(2)).findFirstByOrderBySeqAsc()
        }
    }

    @Test
    fun hasTheRelayButNoScheduleIfDisabled() {
        context.withPropertyValues("booksmanager.outbox.relay.enabled=false").run { started ->
            assertThat(started.getBeansOfType(OutboxRelay::class.java)).hasSize(1)
            assertThat(started.getBeansOfType(OutboxRelayConfig.Scheduling::class.java)).isEmpty()
        }
    }
}
