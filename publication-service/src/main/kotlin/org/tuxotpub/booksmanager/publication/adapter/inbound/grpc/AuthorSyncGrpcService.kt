package org.tuxotpub.booksmanager.publication.adapter.inbound.grpc

import io.grpc.Status
import io.grpc.StatusException
import io.grpc.stub.StreamObserver
import org.slf4j.LoggerFactory
import org.springframework.dao.ConcurrencyFailureException
import org.springframework.stereotype.Component
import org.tuxotpub.booksmanager.grpc.publication.v1.ApplyAuthorPublicationsChangedRequest
import org.tuxotpub.booksmanager.grpc.publication.v1.ApplyAuthorPublicationsChangedResponse
import org.tuxotpub.booksmanager.grpc.publication.v1.AuthorDetails
import org.tuxotpub.booksmanager.grpc.publication.v1.AuthorSyncGrpc
import org.tuxotpub.booksmanager.grpc.publication.v1.ConfirmPublicationAuthorsRequest
import org.tuxotpub.booksmanager.grpc.publication.v1.ConfirmPublicationAuthorsResponse
import org.tuxotpub.booksmanager.grpc.publication.v1.PublicationDetails
import org.tuxotpub.booksmanager.grpc.publication.v1.RejectPublicationAuthorsRequest
import org.tuxotpub.booksmanager.grpc.publication.v1.RejectPublicationAuthorsResponse
import org.tuxotpub.booksmanager.publication.application.port.inbound.AuthorSyncUseCase
import org.tuxotpub.booksmanager.publication.domain.Author
import org.tuxotpub.booksmanager.publication.domain.Publication

/**
 * Inbound gRPC adapter (service `booksmanager.publication.v1.AuthorSync`, publication-grpc-api): author-service's
 * saga calls, handed to the [AuthorSyncUseCase]. Spring gRPC serves every `BindableService` bean.
 * author-service retries a call until it succeeds, so every call must stay idempotent (the use case is).
 *
 * Errors are gRPC statuses with client-safe descriptions (never an exception message of a library):
 * a missing key is `INVALID_ARGUMENT` (not retried), a concurrent update of the same row `ABORTED` (retried by the
 * caller), anything else `INTERNAL` (logged here with its stack trace).
 */
@Component
class AuthorSyncGrpcService(private val authorSync: AuthorSyncUseCase) :
    AuthorSyncGrpc.AuthorSyncImplBase() {

    override fun applyAuthorPublicationsChanged(
        request: ApplyAuthorPublicationsChangedRequest,
        responseObserver: StreamObserver<ApplyAuthorPublicationsChangedResponse>
    ) = respond(responseObserver) {
        val isni = required(request.isni, "isni")
        // unset by older clients: the details stay as they are
        val author = if (request.hasAuthor()) request.author.toDomain(isni) else Author(isni)
        val reply = authorSync.onAuthorPublicationsChanged(
            author,
            request.addedIsbnsList.toSet(),
            request.removedIsbnsList.toSet(),
            request.keptIsbnsList.toSet()
        )
        val confirmed = reply.confirmedPublications.sortedBy { it.isbn }
        ApplyAuthorPublicationsChangedResponse.newBuilder()
            .addAllConfirmedIsbns(confirmed.map { it.isbn })
            .addAllRejectedIsbns(reply.rejectedPublicationIsbns.sorted())
            .addAllConfirmedPublications(confirmed.map { it.toDetails() })
            .build()
    }

    override fun confirmPublicationAuthors(
        request: ConfirmPublicationAuthorsRequest,
        responseObserver: StreamObserver<ConfirmPublicationAuthorsResponse>
    ) = respond(responseObserver) {
        // the authors with their details; older clients send the ISNIs only
        val details = request.authorsList.filter { it.isni.isNotBlank() }.associate {
            it.isni to
                it.toDomain(it.isni)
        }
        val confirmed = (request.isnisList + details.keys).mapTo(LinkedHashSet()) {
            details[it]
                ?: Author(it)
        }
        authorSync.onPublicationAuthorsConfirmed(required(request.isbn, "isbn"), confirmed)
        ConfirmPublicationAuthorsResponse.getDefaultInstance()
    }

    override fun rejectPublicationAuthors(
        request: RejectPublicationAuthorsRequest,
        responseObserver: StreamObserver<RejectPublicationAuthorsResponse>
    ) = respond(responseObserver) {
        authorSync.onPublicationAuthorsRejected(
            required(request.isbn, "isbn"),
            request.isnisList.toSet()
        )
        RejectPublicationAuthorsResponse.getDefaultInstance()
    }

    private fun <T> respond(responseObserver: StreamObserver<T>, handle: () -> T) {
        val response = try {
            handle()
        } catch (e: Exception) {
            responseObserver.onError(toStatus(e))
            return
        }
        responseObserver.onNext(response)
        responseObserver.onCompleted()
    }

    private fun toStatus(e: Exception): StatusException = when (e) {
        is StatusException -> e.also { log.warn("Rejected call: {}", it.status) }

        is ConcurrencyFailureException -> Status.ABORTED.withDescription(
            "Concurrent update, retry the call."
        )
            .asException().also { log.warn("Concurrent update, the caller retries: {}", e.message) }

        else -> Status.INTERNAL.withDescription("Internal error.")
            .asException().also { log.error("Call failed", e) }
    }

    /** proto3 strings are never null, only empty. */
    private fun required(value: String, field: String): String = value.ifBlank {
        throw Status.INVALID_ARGUMENT.withDescription("$field is required.").asException()
    }

    /** proto3 strings are never null: empty stands for a missing value. */
    private fun AuthorDetails.toDomain(isni: String) =
        Author(isni, name.ifEmpty { null }, surname.ifEmpty { null }, email.ifEmpty { null })

    private fun Publication.toDetails(): PublicationDetails = PublicationDetails.newBuilder()
        .setIsbn(isbn)
        .setTitle(title.orEmpty())
        .setDescription(description.orEmpty())
        .setReleaseDate(releaseDate?.toString().orEmpty())
        .setType(type.orEmpty())
        .build()

    private companion object {
        private val log = LoggerFactory.getLogger(AuthorSyncGrpcService::class.java)
    }
}
