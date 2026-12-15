package org.tuxotpub.booksmanager.author.adapter.outbound.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import io.grpc.Context;
import io.grpc.Contexts;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.Server;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.ServerInterceptors;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JCircuitBreakerFactory;
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JConfigurationProperties;
import org.springframework.core.retry.RetryTemplate;
import org.tuxotpub.booksmanager.author.config.PublicationGrpcClientConfig;
import org.tuxotpub.booksmanager.author.domain.Publication;
import org.tuxotpub.booksmanager.grpc.publication.v1.ApplyAuthorPublicationsChangedRequest;
import org.tuxotpub.booksmanager.grpc.publication.v1.ApplyAuthorPublicationsChangedResponse;
import org.tuxotpub.booksmanager.grpc.publication.v1.AuthorDetails;
import org.tuxotpub.booksmanager.grpc.publication.v1.AuthorSyncGrpc;
import org.tuxotpub.booksmanager.grpc.publication.v1.ConfirmPublicationAuthorsRequest;
import org.tuxotpub.booksmanager.grpc.publication.v1.ConfirmPublicationAuthorsResponse;
import org.tuxotpub.booksmanager.grpc.publication.v1.PublicationDetails;

/**
 * The resilience of the gRPC client against a fake publication-service on an in-process server: real
 * Resilience4j circuit breaker (Spring Cloud factory) and Spring retry, configured as in production but with short
 * delays (window of 4 calls, open after 50 % failures, 2 retries).
 */
class PublicationGrpcClientTest {

    private static final Context.Key<String> REQUEST_ID_SEEN = Context.key("x-request-id");
    private static final Metadata.Key<String> REQUEST_ID_HEADER =
            Metadata.Key.of("x-request-id", Metadata.ASCII_STRING_MARSHALLER);

    private static final AuthorPublicationsChangedMessage CHANGE = new AuthorPublicationsChangedMessage(
            "0000000121000016", "name", "surname", "a@test.com", List.of("isbn1", "isbn404"), List.of(), List.of("isbn7"));

    /** What the fake answers for the confirmed isbn1. */
    private static final Publication ISBN1 = new Publication("isbn1", "Title1", null, LocalDate.of(2020, 1, 2), "book");

    /** Fake publication-service: answers each call with the next queued failure, else successfully. */
    private static final class FakePublicationService extends AuthorSyncGrpc.AuthorSyncImplBase {
        final ArrayDeque<Status> failures = new ArrayDeque<>();
        final List<String> requestIds = Collections.synchronizedList(new ArrayList<>());
        volatile int calls;
        volatile boolean slow;
        /** Answer only with confirmed_isbns, like the version before the details. */
        volatile boolean old;
        volatile ApplyAuthorPublicationsChangedRequest lastChange;
        volatile ConfirmPublicationAuthorsRequest lastConfirm;

        @Override
        public void applyAuthorPublicationsChanged(
                ApplyAuthorPublicationsChangedRequest request,
                StreamObserver<ApplyAuthorPublicationsChangedResponse> responseObserver) {
            lastChange = request;
            answer(responseObserver, () -> {
                ApplyAuthorPublicationsChangedResponse.Builder response = ApplyAuthorPublicationsChangedResponse.newBuilder()
                        .addConfirmedIsbns(request.getAddedIsbnsList().getFirst())
                        .addAllRejectedIsbns(request.getAddedIsbnsList().subList(1, request.getAddedIsbnsCount()));
                if (!old) {
                    response.addConfirmedPublications(PublicationDetails.newBuilder()
                            .setIsbn("isbn1").setTitle("Title1").setReleaseDate("2020-01-02").setType("book"));
                }
                return response.build();
            });
        }

        @Override
        public void confirmPublicationAuthors(
                ConfirmPublicationAuthorsRequest request,
                StreamObserver<ConfirmPublicationAuthorsResponse> responseObserver) {
            lastConfirm = request;
            answer(responseObserver, ConfirmPublicationAuthorsResponse::getDefaultInstance);
        }

        private <T> void answer(StreamObserver<T> observer, Supplier<T> response) {
            calls++;
            requestIds.add(REQUEST_ID_SEEN.get());
            if (slow) {
                try {
                    Thread.sleep(1_200); // well past the deadline
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            Status failure = failures.poll();
            if (failure != null) {
                observer.onError(failure.asRuntimeException());
            } else {
                observer.onNext(response.get());
                observer.onCompleted();
            }
        }
    }

    private final FakePublicationService publicationService = new FakePublicationService();
    private Server server;
    private ManagedChannel channel;
    private Resilience4JCircuitBreakerFactory circuitBreakers;
    private PublicationGrpcClient client;

    @BeforeEach
    void start() throws Exception {
        String name = InProcessServerBuilder.generateName();
        ServerInterceptor captureRequestId = new ServerInterceptor() {
            @Override
            public <Q, R> ServerCall.Listener<Q> interceptCall(
                    ServerCall<Q, R> call, Metadata headers, ServerCallHandler<Q, R> next) {
                return Contexts.interceptCall(
                        Context.current().withValue(REQUEST_ID_SEEN, headers.get(REQUEST_ID_HEADER)), call, headers, next);
            }
        };
        server = InProcessServerBuilder.forName(name)
                .addService(ServerInterceptors.intercept(publicationService, captureRequestId)).build().start();
        channel = InProcessChannelBuilder.forName(name).build();

        Resilience4JConfigurationProperties properties = new Resilience4JConfigurationProperties(); // as in application.properties
        properties.setDisableThreadPool(true);
        properties.setDisableTimeLimiterMap(Map.of(PublicationGrpcClient.CIRCUIT_BREAKER, true));
        circuitBreakers = new Resilience4JCircuitBreakerFactory(
                CircuitBreakerRegistry.ofDefaults(), TimeLimiterRegistry.ofDefaults(), null, properties);
        circuitBreakers.configure(
                builder -> builder.circuitBreakerConfig(
                        PublicationGrpcClientConfig.publicationCircuitBreakerConfig(4, 4, 50f, Duration.ofMillis(200), 1)),
                PublicationGrpcClient.CIRCUIT_BREAKER);
        client = new PublicationGrpcClient(
                AuthorSyncGrpc.newBlockingStub(channel),
                circuitBreakers,
                new RetryTemplate(PublicationGrpcClientConfig.publicationRetryPolicy(2, Duration.ofMillis(10), 2.0, Duration.ofMillis(50))),
                Duration.ofMillis(500)); // generous: a slow first call under load must not trip the circuit
    }

    @AfterEach
    void stop() throws InterruptedException {
        channel.shutdownNow();
        server.shutdownNow().awaitTermination(1, TimeUnit.SECONDS);
    }

    private CircuitBreaker circuitBreaker() {
        return circuitBreakers.getCircuitBreakerRegistry().circuitBreaker(PublicationGrpcClient.CIRCUIT_BREAKER);
    }

    @Test
    void returnsTheSagaReplyAndSendsTheRequestId() {
        AuthorPublicationsReplyMessage reply = client.applyAuthorPublicationsChanged(CHANGE, "outbox-1");

        assertThat(reply).isEqualTo(new AuthorPublicationsReplyMessage(Set.of(ISBN1), Set.of("isbn404")));
        assertThat(publicationService.requestIds).containsExactly("outbox-1");
        ApplyAuthorPublicationsChangedRequest sent = publicationService.lastChange;
        assertThat(sent.getAuthor()).isEqualTo(AuthorDetails.newBuilder()
                .setIsni("0000000121000016").setName("name").setSurname("surname").setEmail("a@test.com").build());
        assertThat(sent.getKeptIsbnsList()).containsExactly("isbn7");
    }

    @Test
    void anOlderServersReplyHasTheConfirmedIsbnsOnly() {
        publicationService.old = true;

        AuthorPublicationsReplyMessage reply = client.applyAuthorPublicationsChanged(CHANGE, "outbox-1");

        assertThat(reply.confirmedPublications()).containsExactly(new Publication("isbn1"));
    }

    @Test
    void aChangeWithoutDetailsLeavesTheAuthorUnset() {
        client.applyAuthorPublicationsChanged(new AuthorPublicationsChangedMessage(
                "0000000121000016", null, null, null, List.of("isbn1"), List.of(), List.of()), "outbox-1");

        assertThat(publicationService.lastChange.hasAuthor()).isFalse();
    }

    @Test
    void confirmationsSendTheAuthorsDetails() {
        client.confirmPublicationAuthors(new PublicationAuthorsConfirmedMessage("isbn1", List.of("0000000121000016"),
                List.of(new AuthorDetailsMessage("0000000121000016", "name", null, "a@test.com"))), "outbox-2");

        assertThat(publicationService.lastConfirm.getIsnisList()).containsExactly("0000000121000016");
        assertThat(publicationService.lastConfirm.getAuthorsList()).containsExactly(AuthorDetails.newBuilder()
                .setIsni("0000000121000016").setName("name").setSurname("").setEmail("a@test.com").build());
    }

    @Test
    void transientFailuresAreRetried() {
        publicationService.failures.addAll(List.of(Status.UNAVAILABLE, Status.ABORTED));

        AuthorPublicationsReplyMessage reply = client.applyAuthorPublicationsChanged(CHANGE, "outbox-1");

        assertThat(reply.confirmedPublications()).containsExactly(ISBN1);
        assertThat(publicationService.calls).isEqualTo(3);
    }

    @Test
    void afterTheLastRetryTheLastFailureIsThrown() {
        publicationService.failures.addAll(List.of(Status.UNAVAILABLE, Status.UNAVAILABLE, Status.RESOURCE_EXHAUSTED));

        StatusRuntimeException e = assertThrows(StatusRuntimeException.class,
                () -> client.applyAuthorPublicationsChanged(CHANGE, "outbox-1"));

        assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.RESOURCE_EXHAUSTED);
        assertThat(publicationService.calls).isEqualTo(3); // 1 + 2 retries
    }

    @Test
    void permanentFailuresAreNotRetried() {
        publicationService.failures.add(Status.INVALID_ARGUMENT);

        StatusRuntimeException e = assertThrows(StatusRuntimeException.class,
                () -> client.applyAuthorPublicationsChanged(CHANGE, "outbox-1"));

        assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT);
        assertThat(publicationService.calls).isEqualTo(1);
        assertThat(circuitBreaker().getMetrics().getNumberOfFailedCalls()).isZero(); // a healthy server's answer
    }

    @Test
    void eachAttemptHasADeadline() {
        publicationService.slow = true;

        StatusRuntimeException e = assertThrows(StatusRuntimeException.class,
                () -> client.applyAuthorPublicationsChanged(CHANGE, "outbox-1"));

        assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.DEADLINE_EXCEEDED);
        assertThat(publicationService.calls).isEqualTo(3);
    }

    @Test
    void theCircuitOpensWhenPublicationServiceKeepsFailingAndThenFailsFast() {
        for (int i = 0; i < 6; i++) publicationService.failures.add(Status.UNAVAILABLE);

        // 1st call: 3 failed attempts; 2nd call: the 4th failed attempt opens the circuit, its retry isn't let through
        assertThrows(StatusRuntimeException.class, () -> client.applyAuthorPublicationsChanged(CHANGE, "outbox-1"));
        assertThrows(CallNotPermittedException.class, () -> client.applyAuthorPublicationsChanged(CHANGE, "outbox-1"));
        assertThat(circuitBreaker().getState()).isEqualTo(CircuitBreaker.State.OPEN);
        assertThat(publicationService.calls).isEqualTo(4);

        // open: no call reaches publication-service, and an open circuit is not retried
        assertThrows(CallNotPermittedException.class, () -> client.confirmPublicationAuthors(
                new PublicationAuthorsConfirmedMessage("isbn1", List.of("0000000121000016"), List.of()), "outbox-2"));
        assertThat(publicationService.calls).isEqualTo(4);
    }

    @Test
    void theCircuitClosesAgainOnceTrialCallsSucceed() throws InterruptedException {
        for (int i = 0; i < 4; i++) publicationService.failures.add(Status.UNAVAILABLE);
        assertThrows(StatusRuntimeException.class, () -> client.applyAuthorPublicationsChanged(CHANGE, "outbox-1"));
        assertThrows(CallNotPermittedException.class, () -> client.applyAuthorPublicationsChanged(CHANGE, "outbox-1"));

        Thread.sleep(250); // wait-duration-in-open-state: the next call is a trial (half open)

        assertThat(client.applyAuthorPublicationsChanged(CHANGE, "outbox-1").confirmedPublications()).containsExactly(ISBN1);
        assertThat(circuitBreaker().getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }
}
