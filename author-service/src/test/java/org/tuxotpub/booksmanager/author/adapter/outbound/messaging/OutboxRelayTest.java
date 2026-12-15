package org.tuxotpub.booksmanager.author.adapter.outbound.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.grpc.Status;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.support.TransactionOperations;
import org.tuxotpub.booksmanager.author.application.port.inbound.PublicationSyncUseCase;
import org.tuxotpub.booksmanager.author.domain.Publication;
import tools.jackson.databind.json.JsonMapper;

class OutboxRelayTest {

    private static final Publication ISBN1 = new Publication("isbn1", "Title1", null, null, null);

    private static final String A1 = "0000000121000016";
    private static final AuthorPublicationsChangedMessage CHANGE = new AuthorPublicationsChangedMessage(
            A1, "name", "surname", "a@test.com", List.of("isbn1", "isbn2"), List.of("isbn3"), List.of("isbn4"));

    private final OutboxJpaRepository outboxRepository = mock(OutboxJpaRepository.class);
    private final PublicationGrpcClient publicationService = mock(PublicationGrpcClient.class);
    private final PublicationSyncUseCase publicationSync = mock(PublicationSyncUseCase.class);
    private final OutboxRelay relay = new OutboxRelay(
            outboxRepository, publicationService, publicationSync,
            JsonMapper.builder().build(), TransactionOperations.withoutTransaction());

    private static OutboxEventEntity row(String type, String payload, String key) {
        return new OutboxEventEntity("author", key, type, payload);
    }

    private final OutboxEventEntity changed = row("AuthorPublicationsChanged", """
            {"isni":"%s","name":"name","surname":"surname","email":"a@test.com",
             "addedIsbns":["isbn1","isbn2"],"removedIsbns":["isbn3"],"keptIsbns":["isbn4"]}""".formatted(A1), A1);
    private final OutboxEventEntity confirmed = row("PublicationAuthorsConfirmed", """
            {"isbn":"isbn9","confirmedIsnis":["%1$s"],
             "authors":[{"isni":"%1$s","name":"name","surname":"surname","email":"a@test.com"}]}""".formatted(A1), "isbn9");
    private final OutboxEventEntity rejected =
            row("PublicationAuthorsRejected", "{\"isbn\":\"isbn9\",\"rejectedIsnis\":[\"" + A1 + "\"]}", "isbn9");

    @Test
    void deliversInOrderAppliesTheReplyAndDeletesEachRow() {
        when(outboxRepository.findTop100ByOrderBySeqAsc()).thenReturn(List.of(changed, confirmed, rejected));
        when(publicationService.applyAuthorPublicationsChanged(CHANGE, "outbox-" + changed.getId()))
                .thenReturn(new AuthorPublicationsReplyMessage(Set.of(ISBN1), Set.of("isbn2")));

        assertThat(relay.relayPending()).isEqualTo(3);

        InOrder inOrder = inOrder(publicationService, publicationSync, outboxRepository);
        inOrder.verify(publicationService).applyAuthorPublicationsChanged(CHANGE, "outbox-" + changed.getId());
        inOrder.verify(publicationSync).onAuthorPublicationsConfirmed(A1, Set.of(ISBN1));
        inOrder.verify(publicationSync).onAuthorPublicationsRejected(A1, Set.of("isbn2"));
        inOrder.verify(outboxRepository).deleteById(changed.getId());
        inOrder.verify(publicationService).confirmPublicationAuthors(
                new PublicationAuthorsConfirmedMessage("isbn9", List.of(A1),
                        List.of(new AuthorDetailsMessage(A1, "name", "surname", "a@test.com"))),
                "outbox-" + confirmed.getId());
        inOrder.verify(outboxRepository).deleteById(confirmed.getId());
        inOrder.verify(publicationService).rejectPublicationAuthors(
                new PublicationAuthorsRejectedMessage("isbn9", List.of(A1)), "outbox-" + rejected.getId());
        inOrder.verify(outboxRepository).deleteById(rejected.getId());
    }

    @Test
    void rowsOfTheVersionBeforeTheDetailsAreStillDelivered() {
        OutboxEventEntity oldChange = row("AuthorPublicationsChanged",
                "{\"isni\":\"" + A1 + "\",\"addedIsbns\":[\"isbn1\"],\"removedIsbns\":[]}", A1);
        OutboxEventEntity oldConfirm =
                row("PublicationAuthorsConfirmed", "{\"isbn\":\"isbn9\",\"confirmedIsnis\":[\"" + A1 + "\"]}", "isbn9");
        when(outboxRepository.findTop100ByOrderBySeqAsc()).thenReturn(List.of(oldChange, oldConfirm));
        AuthorPublicationsChangedMessage expected =
                new AuthorPublicationsChangedMessage(A1, null, null, null, List.of("isbn1"), List.of(), List.of());
        when(publicationService.applyAuthorPublicationsChanged(eq(expected), any()))
                .thenReturn(new AuthorPublicationsReplyMessage(Set.of(), Set.of()));

        assertThat(relay.relayPending()).isEqualTo(2);

        verify(publicationService).confirmPublicationAuthors(
                eq(new PublicationAuthorsConfirmedMessage("isbn9", List.of(A1), List.of())), any());
    }

    @Test
    void aReplyWithoutConfirmationsOrRejectionsChangesNothing() {
        when(outboxRepository.findTop100ByOrderBySeqAsc()).thenReturn(List.of(changed));
        when(publicationService.applyAuthorPublicationsChanged(any(), any()))
                .thenReturn(new AuthorPublicationsReplyMessage(Set.of(), Set.of()));

        relay.relayPending();

        verifyNoInteractions(publicationSync);
        verify(outboxRepository).deleteById(changed.getId());
    }

    @Test
    void stopsAtTheFirstUndeliverableRowSoTheOrderIsKept() {
        when(outboxRepository.findTop100ByOrderBySeqAsc()).thenReturn(List.of(changed, confirmed));
        when(publicationService.applyAuthorPublicationsChanged(any(), any())).thenThrow(Status.UNAVAILABLE.asRuntimeException());

        assertThat(relay.relayPending()).isZero();

        verify(outboxRepository, never()).deleteById(any());
        verify(publicationService, never()).confirmPublicationAuthors(any(), any());
    }

    @Test
    void anOpenCircuitStopsTheRun() {
        when(outboxRepository.findTop100ByOrderBySeqAsc()).thenReturn(List.of(confirmed, rejected));
        doThrow(CallNotPermittedException.createCallNotPermittedException(CircuitBreaker.ofDefaults("publication-service")))
                .when(publicationService).confirmPublicationAuthors(any(), any());

        assertThat(relay.relayPending()).isZero();

        verify(publicationService, never()).rejectPublicationAuthors(any(), any());
    }

    @Test
    void rowsThatCanNeverBeDeliveredAreDroppedSoTheyDontBlockTheOthers() {
        OutboxEventEntity garbage = row("AuthorPublicationsChanged", "{not json", A1);
        OutboxEventEntity unknownType = row("SomethingElse", "{}", A1);
        when(outboxRepository.findTop100ByOrderBySeqAsc()).thenReturn(List.of(garbage, unknownType, confirmed, rejected));
        doThrow(Status.INVALID_ARGUMENT.asRuntimeException())
                .when(publicationService).confirmPublicationAuthors(any(), any());

        assertThat(relay.relayPending()).isEqualTo(4);

        verify(outboxRepository).deleteById(garbage.getId());
        verify(outboxRepository).deleteById(unknownType.getId());
        verify(outboxRepository).deleteById(confirmed.getId()); // rejected as invalid by publication-service
        verify(publicationService).rejectPublicationAuthors(any(), eq("outbox-" + rejected.getId()));
        verify(outboxRepository).deleteById(rejected.getId());
    }
}
