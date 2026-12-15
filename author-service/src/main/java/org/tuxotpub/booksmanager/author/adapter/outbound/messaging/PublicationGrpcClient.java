package org.tuxotpub.booksmanager.author.adapter.outbound.messaging;

import java.time.Duration;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;

import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.MetadataUtils;
import org.springframework.cloud.client.circuitbreaker.CircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory;
import org.springframework.core.retry.RetryException;
import org.springframework.core.retry.RetryTemplate;
import org.tuxotpub.booksmanager.author.domain.Publication;
import org.tuxotpub.booksmanager.grpc.publication.v1.ApplyAuthorPublicationsChangedRequest;
import org.tuxotpub.booksmanager.grpc.publication.v1.ApplyAuthorPublicationsChangedResponse;
import org.tuxotpub.booksmanager.grpc.publication.v1.AuthorDetails;
import org.tuxotpub.booksmanager.grpc.publication.v1.AuthorSyncGrpc.AuthorSyncBlockingStub;
import org.tuxotpub.booksmanager.grpc.publication.v1.ConfirmPublicationAuthorsRequest;
import org.tuxotpub.booksmanager.grpc.publication.v1.RejectPublicationAuthorsRequest;

/**
 * gRPC client of publication-service (service {@code AuthorSync}, publication-grpc-api), made resilient:
 *
 * <ul>
 *   <li>every attempt has its own deadline ({@code deadline}),</li>
 *   <li>attempts go through the Spring Cloud CircuitBreaker {@link #CIRCUIT_BREAKER} (Resilience4j, see
 *       {@code config/PublicationGrpcClientConfig}): while publication-service keeps failing, the circuit opens and
 *       calls fail at once with {@code CallNotPermittedException} instead of waiting for a deadline each,</li>
 *   <li>transient failures ({@link #isTransient}: unavailable, deadline exceeded, aborted, resource exhausted) are
 *       retried with exponential backoff by the {@link RetryTemplate} (Spring Framework's core retry) around the
 *       circuit breaker, so each attempt is recorded by the circuit breaker, and an open circuit is not retried.</li>
 * </ul>
 *
 * <p>Retry ∘ CircuitBreaker ∘ deadline is the order Resilience4j itself applies. A call that still fails throws the
 * last exception (a {@link StatusRuntimeException} or {@code CallNotPermittedException}); {@link OutboxRelay} keeps
 * the event and tries again later. Every call is idempotent on the server, so retrying one that did reach it is safe.
 * Created by {@code config/PublicationGrpcClientConfig}.
 */
public class PublicationGrpcClient {

    /** Id of the circuit breaker (its configuration and metrics). */
    public static final String CIRCUIT_BREAKER = "publication-service";

    private static final Metadata.Key<String> REQUEST_ID = Metadata.Key.of("x-request-id", Metadata.ASCII_STRING_MARSHALLER);

    private static final Set<Status.Code> TRANSIENT = Set.of(
            Status.Code.UNAVAILABLE, Status.Code.DEADLINE_EXCEEDED, Status.Code.ABORTED, Status.Code.RESOURCE_EXHAUSTED);

    private final AuthorSyncBlockingStub stub;
    private final CircuitBreaker circuitBreaker;
    private final RetryTemplate retryTemplate;
    private final Duration deadline;

    public PublicationGrpcClient(
            AuthorSyncBlockingStub stub,
            CircuitBreakerFactory<?, ?> circuitBreakers,
            RetryTemplate retryTemplate,
            Duration deadline) {
        this.stub = stub;
        this.circuitBreaker = circuitBreakers.create(CIRCUIT_BREAKER);
        this.retryTemplate = retryTemplate;
        this.deadline = deadline;
    }

    /** Worth another attempt: the server is (or was) unreachable, overloaded or saw a concurrent update. */
    public static boolean isTransient(Throwable e) {
        return e instanceof StatusRuntimeException s && TRANSIENT.contains(s.getStatus().getCode());
    }

    /**
     * Saga step: author {@code message.isni}'s references (or details) changed; returns which added publications were
     * linked (with their details) and which are unknown.
     */
    public AuthorPublicationsReplyMessage applyAuthorPublicationsChanged(AuthorPublicationsChangedMessage message, String requestId) {
        ApplyAuthorPublicationsChangedRequest.Builder builder = ApplyAuthorPublicationsChangedRequest.newBuilder()
                .setIsni(message.isni())
                .addAllAddedIsbns(message.addedIsbns())
                .addAllRemovedIsbns(message.removedIsbns())
                .addAllKeptIsbns(message.keptIsbns());
        // outbox rows of the version before the details have none: leave `author` unset
        if (message.name() != null || message.surname() != null || message.email() != null) {
            builder.setAuthor(details(new AuthorDetailsMessage(message.isni(), message.name(), message.surname(), message.email())));
        }
        ApplyAuthorPublicationsChangedRequest request = builder.build();
        ApplyAuthorPublicationsChangedResponse response = call(requestId, it -> it.applyAuthorPublicationsChanged(request));
        return new AuthorPublicationsReplyMessage(confirmedPublications(response), new LinkedHashSet<>(response.getRejectedIsbnsList()));
    }

    /** The confirmed publications with their details; those an older server sent only the ISBN of with that alone. */
    private static Set<Publication> confirmedPublications(ApplyAuthorPublicationsChangedResponse response) {
        Map<String, Publication> confirmed = new LinkedHashMap<>();
        response.getConfirmedPublicationsList().forEach(it -> confirmed.putIfAbsent(it.getIsbn(), new Publication(
                it.getIsbn(),
                emptyToNull(it.getTitle()),
                emptyToNull(it.getDescription()),
                it.getReleaseDate().isEmpty() ? null : LocalDate.parse(it.getReleaseDate()),
                emptyToNull(it.getType()))));
        response.getConfirmedIsbnsList().forEach(isbn -> confirmed.putIfAbsent(isbn, new Publication(isbn)));
        return new LinkedHashSet<>(confirmed.values());
    }

    private static AuthorDetails details(AuthorDetailsMessage author) {
        return AuthorDetails.newBuilder()
                .setIsni(author.isni())
                .setName(nullToEmpty(author.name()))
                .setSurname(nullToEmpty(author.surname()))
                .setEmail(nullToEmpty(author.email()))
                .build();
    }

    /** proto3 strings can't be null: empty stands for a missing value. */
    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static String emptyToNull(String value) {
        return value.isEmpty() ? null : value;
    }

    /** Saga reply: the authors publication {@code message.isbn} added exist here and are linked. */
    public void confirmPublicationAuthors(PublicationAuthorsConfirmedMessage message, String requestId) {
        ConfirmPublicationAuthorsRequest request = ConfirmPublicationAuthorsRequest.newBuilder()
                .setIsbn(message.isbn())
                .addAllIsnis(message.confirmedIsnis())
                .addAllAuthors(message.authors().stream().map(PublicationGrpcClient::details).toList())
                .build();
        call(requestId, it -> it.confirmPublicationAuthors(request));
    }

    /** Saga reply (compensation): the authors publication {@code message.isbn} added don't exist here. */
    public void rejectPublicationAuthors(PublicationAuthorsRejectedMessage message, String requestId) {
        RejectPublicationAuthorsRequest request = RejectPublicationAuthorsRequest.newBuilder()
                .setIsbn(message.isbn()).addAllIsnis(message.rejectedIsnis()).build();
        call(requestId, it -> it.rejectPublicationAuthors(request));
    }

    /** One logical call: retried attempts, each through the circuit breaker and with its own deadline. */
    private <T> T call(String requestId, Function<AuthorSyncBlockingStub, T> rpc) {
        Metadata headers = new Metadata();
        headers.put(REQUEST_ID, requestId);
        Supplier<T> attempt = () -> rpc.apply(stub
                .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers))
                .withDeadlineAfter(deadline.toMillis(), TimeUnit.MILLISECONDS));
        // the fallback rethrows: the retry policy and the caller need the real failure, not a substitute result
        Function<Throwable, T> rethrow = e -> {
            throw unchecked(e);
        };
        try {
            return retryTemplate.execute(() -> circuitBreaker.run(attempt, rethrow));
        } catch (RetryException e) {
            throw unchecked(e.getLastException());
        }
    }

    /** The failures of a gRPC call and of the circuit breaker are unchecked; anything else is wrapped. */
    private static RuntimeException unchecked(Throwable e) {
        if (e instanceof RuntimeException r) return r;
        if (e instanceof Error error) throw error;
        return new IllegalStateException(e);
    }
}
