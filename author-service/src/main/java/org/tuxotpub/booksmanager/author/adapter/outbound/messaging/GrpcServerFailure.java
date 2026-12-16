package org.tuxotpub.booksmanager.author.adapter.outbound.messaging;

import java.util.Set;
import java.util.function.Predicate;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;

/**
 * Counts against publication-service's health: it is unreachable, too slow or failing. The failure predicate of the
 * circuit breaker {@link PublicationGrpcClient#CIRCUIT_BREAKER}
 * ({@code resilience4j.circuitbreaker.instances.publication-service.record-failure-predicate}). Not the answers of a
 * healthy server ({@code INVALID_ARGUMENT}, {@code ABORTED} for a concurrent update, ...): those count as successful
 * calls.
 */
public class GrpcServerFailure implements Predicate<Throwable> {

    private static final Set<Status.Code> SERVER_FAILURES = Set.of(
            Status.Code.UNAVAILABLE, Status.Code.DEADLINE_EXCEEDED, Status.Code.RESOURCE_EXHAUSTED,
            Status.Code.INTERNAL, Status.Code.UNKNOWN, Status.Code.UNIMPLEMENTED);

    @Override
    public boolean test(Throwable e) {
        return e instanceof StatusRuntimeException s && SERVER_FAILURES.contains(s.getStatus().getCode());
    }
}
