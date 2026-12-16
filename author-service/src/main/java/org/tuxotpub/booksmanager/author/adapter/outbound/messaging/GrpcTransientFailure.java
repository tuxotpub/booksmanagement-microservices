package org.tuxotpub.booksmanager.author.adapter.outbound.messaging;

import java.util.Set;
import java.util.function.Predicate;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;

/**
 * Worth another attempt: the server is (or was) unreachable, overloaded or saw a concurrent update. The retry
 * predicate of {@link PublicationGrpcClient#RETRY}
 * ({@code resilience4j.retry.instances.publication-service.retry-exception-predicate}); anything else, including an
 * open circuit ({@code CallNotPermittedException}), is thrown at once.
 */
public class GrpcTransientFailure implements Predicate<Throwable> {

    private static final Set<Status.Code> TRANSIENT = Set.of(
            Status.Code.UNAVAILABLE, Status.Code.DEADLINE_EXCEEDED, Status.Code.ABORTED, Status.Code.RESOURCE_EXHAUSTED);

    @Override
    public boolean test(Throwable e) {
        return e instanceof StatusRuntimeException s && TRANSIENT.contains(s.getStatus().getCode());
    }
}
