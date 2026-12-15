package org.tuxotpub.booksmanager.author.adapter.outbound.messaging;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.tuxotpub.booksmanager.author.application.port.outbound.AuthorEventPublisherPort;
import org.tuxotpub.booksmanager.author.domain.AuthorPublicationsChanged;
import org.tuxotpub.booksmanager.author.domain.PublicationAuthorsConfirmed;
import org.tuxotpub.booksmanager.author.domain.PublicationAuthorsRejected;
import tools.jackson.databind.json.JsonMapper;

/**
 * Outbound adapter: implements {@link AuthorEventPublisherPort} with the transactional outbox pattern.
 * The event row is inserted into {@code bm.outbox} in the caller's transaction (hence {@code MANDATORY}), so it exists
 * if and only if the change commits; {@link OutboxRelay} then delivers it to publication-service (gRPC) and deletes it.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
@RequiredArgsConstructor
public class AuthorOutboxEventPublisher implements AuthorEventPublisherPort {

    public static final String AGGREGATE_TYPE = "author";
    public static final String PUBLICATIONS_CHANGED = "AuthorPublicationsChanged";
    public static final String PUBLICATION_AUTHORS_CONFIRMED = "PublicationAuthorsConfirmed";
    public static final String PUBLICATION_AUTHORS_REJECTED = "PublicationAuthorsRejected";

    private final OutboxJpaRepository outboxRepository;
    private final JsonMapper jsonMapper;

    /** Key = the author's ISNI. */
    @Override
    public void publish(AuthorPublicationsChanged event) {
        write(event.authorIsni(), PUBLICATIONS_CHANGED, AuthorPublicationsChangedMessage.of(event));
    }

    /** Key = the ISBN of the publication to confirm, so replies for one publication stay ordered. */
    @Override
    public void publish(PublicationAuthorsConfirmed event) {
        write(event.publicationIsbn(), PUBLICATION_AUTHORS_CONFIRMED, PublicationAuthorsConfirmedMessage.of(event));
    }

    /** Key = the ISBN of the publication to compensate, so replies for one publication stay ordered. */
    @Override
    public void publish(PublicationAuthorsRejected event) {
        write(event.publicationIsbn(), PUBLICATION_AUTHORS_REJECTED, PublicationAuthorsRejectedMessage.of(event));
    }

    private void write(String aggregateId, String type, Object message) {
        OutboxEventEntity row = new OutboxEventEntity(AGGREGATE_TYPE, aggregateId, type, jsonMapper.writeValueAsString(message));
        outboxRepository.saveAndFlush(row);
    }
}
