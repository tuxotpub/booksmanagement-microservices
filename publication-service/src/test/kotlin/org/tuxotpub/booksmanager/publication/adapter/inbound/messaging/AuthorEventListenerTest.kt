package org.tuxotpub.booksmanager.publication.adapter.inbound.messaging

import java.nio.charset.StandardCharsets
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.tuxotpub.booksmanager.publication.application.port.inbound.AuthorSyncUseCase
import org.tuxotpub.booksmanager.publication.domain.Author
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.kotlinModule

class AuthorEventListenerTest {

    private companion object {
        const val A1 = "0000000121000016"
    }

    private val authorSync: AuthorSyncUseCase = mock()
    private val listener = AuthorEventListener(
        authorSync,
        JsonMapper.builder().addModule(kotlinModule()).build()
    )

    private fun record(eventType: String?, value: String?): ConsumerRecord<String, String> {
        val record =
            ConsumerRecord<String, String>(AuthorEventListener.EVENTS_TOPIC, 0, 0L, A1, value)
        if (eventType != null) {
            record.headers().add(
                EventRecords.EVENT_TYPE_HEADER,
                eventType.toByteArray(StandardCharsets.UTF_8)
            )
        }
        return record
    }

    @Test
    fun appliesAuthorPublicationsChanged() {
        listener.onMessage(
            record(
                "AuthorPublicationsChanged",
                """{"isni":"$A1","name":"n","surname":"s","email":"e@test.com",""" +
                    """"addedIsbns":["isbn1","isbn2"],"removedIsbns":["isbn3"],"keptIsbns":["isbn4"],"futureField":true}"""
            )
        )
        verify(authorSync).onAuthorPublicationsChanged(
            Author(A1, "n", "s", "e@test.com"),
            setOf("isbn1", "isbn2"),
            setOf("isbn3"),
            setOf("isbn4")
        )
    }

    @Test
    fun missingListsMeanNoChangeAndMissingDetailsAreNull() {
        listener.onMessage(
            record("AuthorPublicationsChanged", """{"isni":"$A1","addedIsbns":["isbn1"]}""")
        )
        verify(authorSync)
            .onAuthorPublicationsChanged(Author(A1), setOf("isbn1"), emptySet(), emptySet())
    }

    @Test
    fun ignoresOtherEventTypesAndTombstones() {
        listener.onMessage(record("PublicationAuthorsRejected", """{"isbn":"isbn9"}"""))
        listener.onMessage(record(null, """{"isni":"$A1"}"""))
        listener.onMessage(record("AuthorPublicationsChanged", null))
        verifyNoInteractions(authorSync)
    }
}
