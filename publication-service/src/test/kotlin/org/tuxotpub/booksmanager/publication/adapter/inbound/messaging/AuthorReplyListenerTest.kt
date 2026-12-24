package org.tuxotpub.booksmanager.publication.adapter.inbound.messaging

import java.nio.charset.StandardCharsets
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import org.slf4j.MDC
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory
import org.tuxotpub.booksmanager.common.aop.CorrelationIdAop
import org.tuxotpub.booksmanager.common.logging.CorrelationIdFilter
import org.tuxotpub.booksmanager.publication.application.port.inbound.AuthorSyncUseCase
import org.tuxotpub.booksmanager.publication.domain.Isbn
import org.tuxotpub.booksmanager.publication.domain.authorOf
import org.tuxotpub.booksmanager.publication.domain.isnis
import org.tuxotpub.booksmanager.publication.domain.sameStates
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.kotlinModule

class AuthorReplyListenerTest {

    private companion object {
        const val A1 = "0000000121000016"
    }

    private val authorSync: AuthorSyncUseCase = mock()
    private val listener = AuthorReplyListener(
        authorSync,
        JsonMapper.builder().addModule(kotlinModule()).build()
    )

    private fun record(eventType: String?, value: String?): ConsumerRecord<String, String> {
        val record =
            ConsumerRecord<String, String>(AuthorReplyListener.REPLIES_TOPIC, 0, 0L, "isbn9", value)
        if (eventType != null) {
            record.headers().add(
                EventRecords.EVENT_TYPE_HEADER,
                eventType.toByteArray(StandardCharsets.UTF_8)
            )
        }
        return record
    }

    @Test
    fun appliesPublicationAuthorsConfirmedWithTheAuthorsDetails() {
        listener.onMessage(
            record(
                "PublicationAuthorsConfirmed",
                """{"isbn":"isbn9","confirmedIsnis":["$A1","a2"],""" +
                    """"authors":[{"isni":"$A1","name":"n","surname":"s","email":"e@test.com"}],"futureField":true}"""
            )
        )
        verify(authorSync).onPublicationAuthorsConfirmed(
            eq(Isbn("isbn9")),
            sameStates(authorOf(A1, "n", "s", "e@test.com"), authorOf("a2"))
        )
    }

    @Test
    fun appliesPublicationAuthorsRejected() {
        listener.onMessage(
            record("PublicationAuthorsRejected", """{"isbn":"isbn9","rejectedIsnis":["$A1"]}""")
        )
        verify(authorSync).onPublicationAuthorsRejected(Isbn("isbn9"), isnis(A1))
    }

    @Test
    fun confirmedAuthorsWithoutDetailsStandForThemselves() {
        listener.onMessage(
            record(
                "PublicationAuthorsConfirmed",
                """{"isbn":"isbn9","confirmedIsnis":["$A1"]}"""
            )
        )
        verify(authorSync).onPublicationAuthorsConfirmed(
            eq(Isbn("isbn9")),
            sameStates(authorOf(A1))
        )
    }

    @Test
    fun missingDetailFieldsOfConfirmedAuthorsAreNull() {
        listener.onMessage(
            record(
                "PublicationAuthorsConfirmed",
                """{"isbn":"isbn9","authors":[{"isni":"$A1"}]}"""
            )
        )
        verify(authorSync).onPublicationAuthorsConfirmed(
            eq(Isbn("isbn9")),
            sameStates(authorOf(A1))
        )
    }

    @Test
    fun missingRejectedListMeansNoRejection() {
        listener.onMessage(record("PublicationAuthorsRejected", """{"isbn":"isbn9"}"""))
        verify(authorSync).onPublicationAuthorsRejected(Isbn("isbn9"), emptySet())
    }

    @Test
    fun ignoresOtherEventTypesAndTombstones() {
        listener.onMessage(record("AuthorPublicationsChanged", """{"isni":"$A1"}"""))
        listener.onMessage(record(null, """{"isni":"$A1"}"""))
        listener.onMessage(record("PublicationAuthorsConfirmed", null))
        verifyNoInteractions(authorSync)
    }

    @Test
    fun handlesTheRecordWithItsCoordinatesAsCorrelationId() {
        var correlationId: String? = null
        doAnswer { correlationId = MDC.get(CorrelationIdFilter.MDC_KEY) }
            .whenever(authorSync).onPublicationAuthorsRejected(any(), any())
        val factory = AspectJProxyFactory(listener)
        factory.addAspect(CorrelationIdAop())
        val proxy = factory.getProxy<AuthorReplyListener>()

        proxy.onMessage(record("PublicationAuthorsRejected", """{"isbn":"isbn9"}"""))

        assertThat(correlationId).isEqualTo("${AuthorReplyListener.REPLIES_TOPIC}-0@0")
        assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull()
    }
}
