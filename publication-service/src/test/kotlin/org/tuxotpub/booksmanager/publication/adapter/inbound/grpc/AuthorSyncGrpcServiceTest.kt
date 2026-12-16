package org.tuxotpub.booksmanager.publication.adapter.inbound.grpc

import io.grpc.ManagedChannel
import io.grpc.Metadata
import io.grpc.Server
import io.grpc.ServerInterceptors
import io.grpc.Status
import io.grpc.StatusRuntimeException
import io.grpc.inprocess.InProcessChannelBuilder
import io.grpc.inprocess.InProcessServerBuilder
import io.grpc.stub.MetadataUtils
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import org.slf4j.MDC
import org.springframework.dao.OptimisticLockingFailureException
import org.tuxotpub.booksmanager.grpc.publication.v1.ApplyAuthorPublicationsChangedRequest
import org.tuxotpub.booksmanager.grpc.publication.v1.AuthorDetails
import org.tuxotpub.booksmanager.grpc.publication.v1.AuthorSyncGrpc
import org.tuxotpub.booksmanager.grpc.publication.v1.ConfirmPublicationAuthorsRequest
import org.tuxotpub.booksmanager.grpc.publication.v1.PublicationDetails
import org.tuxotpub.booksmanager.grpc.publication.v1.RejectPublicationAuthorsRequest
import org.tuxotpub.booksmanager.publication.application.port.inbound.AuthorSyncUseCase
import org.tuxotpub.booksmanager.publication.domain.Author
import org.tuxotpub.booksmanager.publication.domain.AuthorPublicationsReply
import org.tuxotpub.booksmanager.publication.domain.Publication

/** The gRPC adapter over a real (in-process) server and channel, the use case mocked. */
class AuthorSyncGrpcServiceTest {

    private val authorSync: AuthorSyncUseCase = mock()
    private lateinit var server: Server
    private lateinit var channel: ManagedChannel
    private lateinit var stub: AuthorSyncGrpc.AuthorSyncBlockingStub

    private companion object {
        const val A1 = "0000000121000016"
        const val A2 = "0000000121000024"
    }

    @BeforeEach
    fun start() {
        val name = InProcessServerBuilder.generateName()
        val service = ServerInterceptors.intercept(
            AuthorSyncGrpcService(authorSync),
            CorrelationIdServerInterceptor()
        )
        server =
            InProcessServerBuilder.forName(
                name
            ).directExecutor().addService(service).build().start()
        channel = InProcessChannelBuilder.forName(name).directExecutor().build()
        stub = AuthorSyncGrpc.newBlockingStub(channel)
    }

    @AfterEach
    fun stop() {
        channel.shutdownNow()
        server.shutdownNow()
    }

    @Test
    fun appliesTheChangeAndAnswersTheSagaReply() {
        val author = Author(A1, "name", null, "a@test.com")
        val publication =
            Publication(isbn = "isbn1", title = "Title1", releaseDate = LocalDate.of(2020, 1, 2))
        whenever(
            authorSync.onAuthorPublicationsChanged(
                author,
                setOf("isbn1", "isbn404"),
                setOf("isbn2"),
                setOf("isbn3")
            )
        )
            .thenReturn(AuthorPublicationsReply(A1, listOf(publication), setOf("isbn404")))

        val response = stub.applyAuthorPublicationsChanged(
            ApplyAuthorPublicationsChangedRequest.newBuilder()
                .setIsni(
                    A1
                ).addAddedIsbns(
                    "isbn1"
                ).addAddedIsbns("isbn404").addRemovedIsbns("isbn2").addKeptIsbns("isbn3")
                .setAuthor(
                    AuthorDetails.newBuilder().setIsni(A1).setName("name").setEmail("a@test.com")
                ) // surname empty: null
                .build()
        )

        assertThat(response.confirmedIsbnsList).containsExactly("isbn1")
        assertThat(response.rejectedIsbnsList).containsExactly("isbn404")
        assertThat(response.confirmedPublicationsList).containsExactly(
            PublicationDetails.newBuilder().setIsbn(
                "isbn1"
            ).setTitle("Title1").setReleaseDate("2020-01-02").build()
        )
    }

    @Test
    fun aChangeOfAnOlderClientHasNoAuthorDetails() {
        whenever(
            authorSync.onAuthorPublicationsChanged(
                Author(A1),
                setOf("isbn1"),
                emptySet(),
                emptySet()
            )
        )
            .thenReturn(AuthorPublicationsReply(A1))

        stub.applyAuthorPublicationsChanged(
            ApplyAuthorPublicationsChangedRequest.newBuilder().setIsni(
                A1
            ).addAddedIsbns("isbn1").build()
        )

        verify(
            authorSync
        ).onAuthorPublicationsChanged(Author(A1), setOf("isbn1"), emptySet(), emptySet())
    }

    @Test
    fun confirmsAndCompensatesThePublicationsReferences() {
        stub.confirmPublicationAuthors(
            ConfirmPublicationAuthorsRequest.newBuilder().setIsbn("isbn1").addIsnis(A1).addIsnis(A2)
                .addAuthors(
                    AuthorDetails.newBuilder().setIsni(
                        A1
                    ).setName("n").setSurname("s").setEmail("e@test.com")
                )
                .build()
        )
        stub.rejectPublicationAuthors(
            RejectPublicationAuthorsRequest.newBuilder().setIsbn("isbn1").addIsnis(A2).build()
        )

        // A2 without details (as from an older client): its ISNI only
        verify(
            authorSync
        ).onPublicationAuthorsConfirmed(
            "isbn1",
            setOf(Author(A1, "n", "s", "e@test.com"), Author(A2))
        )
        verify(authorSync).onPublicationAuthorsRejected("isbn1", setOf(A2))
    }

    @Test
    fun aMissingKeyIsAnInvalidArgument() {
        val e = assertThrows<StatusRuntimeException> {
            stub.confirmPublicationAuthors(
                ConfirmPublicationAuthorsRequest.newBuilder().addIsnis(A1).build()
            )
        }
        assertThat(e.status.code).isEqualTo(Status.Code.INVALID_ARGUMENT)
        assertThat(e.status.description).isEqualTo("isbn is required.")
        verifyNoInteractions(authorSync)
    }

    @Test
    fun aConcurrentUpdateIsAbortedSoTheCallerRetries() {
        whenever(
            authorSync.onPublicationAuthorsConfirmed(any(), any())
        ).thenThrow(OptimisticLockingFailureException("row version 3"))

        val e = assertThrows<StatusRuntimeException> {
            stub.confirmPublicationAuthors(
                ConfirmPublicationAuthorsRequest.newBuilder().setIsbn("isbn1").addIsnis(A1).build()
            )
        }

        assertThat(e.status.code).isEqualTo(Status.Code.ABORTED)
        assertThat(e.status.description).doesNotContain("row version")
    }

    @Test
    fun unexpectedFailuresAreInternalWithoutInternals() {
        whenever(
            authorSync.onPublicationAuthorsRejected(any(), any())
        ).thenThrow(IllegalStateException("jdbc:h2:secret"))

        val e = assertThrows<StatusRuntimeException> {
            stub.rejectPublicationAuthors(
                RejectPublicationAuthorsRequest.newBuilder().setIsbn("isbn1").addIsnis(A1).build()
            )
        }

        assertThat(e.status.code).isEqualTo(Status.Code.INTERNAL)
        assertThat(e.status.description).isEqualTo("Internal error.")
    }

    @Test
    fun theCallersRequestIdIsTheCorrelationId() {
        var correlationId: String? = null
        doAnswer { correlationId = MDC.get("correlationId") }
            .whenever(authorSync).onPublicationAuthorsConfirmed(any(), any())
        val headers = Metadata().apply {
            put(CorrelationIdServerInterceptor.REQUEST_ID, "outbox-42")
        }

        stub.withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers))
            .confirmPublicationAuthors(
                ConfirmPublicationAuthorsRequest.newBuilder().setIsbn("isbn1").addIsnis(A1).build()
            )

        assertThat(correlationId).isEqualTo("outbox-42")
        assertThat(MDC.get("correlationId")).isNull()
    }
}
