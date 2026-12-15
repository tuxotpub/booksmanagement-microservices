package org.tuxotpub.booksmanager.author.adapter.outbound.messaging;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;
import org.tuxotpub.booksmanager.author.application.port.inbound.PublicationSyncUseCase;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Delivers the transactional outbox ({@code bm.outbox}, written by {@link AuthorOutboxEventPublisher}) to
 * publication-service over gRPC ({@link PublicationGrpcClient}): oldest row first, each deleted once
 * publication-service has accepted it. The answer to an {@code AuthorPublicationsChanged} is the saga reply: its
 * confirmed and rejected publications are applied through the {@link PublicationSyncUseCase} in the transaction that
 * deletes the row.
 *
 * <p>Delivery is at-least-once and in order: the run stops at the first row that can't be delivered
 * (publication-service down, circuit open, ...) and the next run starts again with it; publication-service's calls are
 * idempotent. A row that can never be delivered (unparsable payload, or rejected by publication-service as invalid) is
 * logged at ERROR with its payload and dropped, so it doesn't block the rows behind it.
 * Triggered by {@code config/OutboxRelayConfig} (scheduled); one relay per database: with several instances of this
 * service, only one may run it ({@code booksmanager.outbox.relay.enabled}), otherwise rows of one key may be delivered
 * out of order.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxRelay {

    /** MDC key of the correlation id, the same as for HTTP requests (CorrelationIdFilter). */
    public static final String MDC_KEY = "correlationId";

    private final OutboxJpaRepository outboxRepository;
    private final PublicationGrpcClient publicationService;
    private final PublicationSyncUseCase publicationSync;
    private final JsonMapper jsonMapper;
    private final TransactionOperations transactions;

    /** Delivers the pending rows (at most one batch); returns how many were delivered or dropped. */
    public int relayPending() {
        int done = 0;
        for (OutboxEventEntity row : outboxRepository.findTop100ByOrderBySeqAsc()) {
            // publication-service logs the call under the same id (x-request-id)
            String correlationId = "outbox-" + row.getId();
            boolean delivered;
            try (MDC.MDCCloseable ignored = MDC.putCloseable(MDC_KEY, correlationId)) {
                delivered = deliverOrDrop(row, correlationId);
            }
            if (!delivered) break;
            done++;
        }
        return done;
    }

    /** {@code false} if {@code row} must stay for a later run. */
    private boolean deliverOrDrop(OutboxEventEntity row, String requestId) {
        try {
            deliver(row, requestId);
            log.debug("Delivered {} (key {})", row.getType(), row.getAggregateId());
            return true;
        } catch (Exception e) {
            if (isPermanent(e)) {
                log.error("Dropping undeliverable {} (key {}, payload {})", row.getType(), row.getAggregateId(), row.getPayload(), e);
                outboxRepository.deleteById(row.getId());
                return true;
            }
            if (e instanceof CallNotPermittedException) {
                log.debug("Circuit open, {} (key {}) waits: {}", row.getType(), row.getAggregateId(), e.getMessage());
            } else {
                log.warn("Delivering {} (key {}) to publication-service failed, retrying later: {}",
                        row.getType(), row.getAggregateId(), e.toString());
            }
            return false;
        }
    }

    private void deliver(OutboxEventEntity row, String requestId) {
        String payload = row.getPayload();
        if (payload == null) throw new IllegalStateException("Outbox row " + row.getId() + " has no payload");
        String type = row.getType() == null ? "" : row.getType();
        switch (type) {
            case AuthorOutboxEventPublisher.PUBLICATIONS_CHANGED -> {
                AuthorPublicationsChangedMessage message = jsonMapper.readValue(payload, AuthorPublicationsChangedMessage.class);
                AuthorPublicationsReplyMessage reply = publicationService.applyAuthorPublicationsChanged(message, requestId);
                transactions.executeWithoutResult(status -> {
                    if (!reply.confirmedPublications().isEmpty()) {
                        publicationSync.onAuthorPublicationsConfirmed(message.isni(), reply.confirmedPublications());
                    }
                    if (!reply.rejectedIsbns().isEmpty()) {
                        publicationSync.onAuthorPublicationsRejected(message.isni(), reply.rejectedIsbns());
                    }
                    outboxRepository.deleteById(row.getId());
                });
            }
            case AuthorOutboxEventPublisher.PUBLICATION_AUTHORS_CONFIRMED -> {
                publicationService.confirmPublicationAuthors(
                        jsonMapper.readValue(payload, PublicationAuthorsConfirmedMessage.class), requestId);
                outboxRepository.deleteById(row.getId());
            }
            case AuthorOutboxEventPublisher.PUBLICATION_AUTHORS_REJECTED -> {
                publicationService.rejectPublicationAuthors(
                        jsonMapper.readValue(payload, PublicationAuthorsRejectedMessage.class), requestId);
                outboxRepository.deleteById(row.getId());
            }
            default -> throw new UnknownOutboxEventException(row.getType());
        }
    }

    /** Retrying cannot fix these. */
    private static boolean isPermanent(Exception e) {
        return e instanceof JacksonException
                || e instanceof UnknownOutboxEventException
                || (e instanceof StatusRuntimeException s && s.getStatus().getCode() == Status.Code.INVALID_ARGUMENT);
    }

    private static final class UnknownOutboxEventException extends RuntimeException {
        UnknownOutboxEventException(String type) {
            super("Unknown outbox event type " + type);
        }
    }
}
