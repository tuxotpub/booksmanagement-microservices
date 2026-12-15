package org.tuxotpub.booksmanager.author.adapter.outbound.messaging;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Transactional outbox row (table {@code bm.outbox}): an event for publication-service, written in the business
 * transaction. {@link OutboxRelay} delivers the rows in {@code seq} order over gRPC and deletes each one once it is
 * delivered. {@code aggregateid} is the public key the event is about (an ISNI or ISBN), {@code type} the event type,
 * {@code payload} its JSON.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "outbox")
public class OutboxEventEntity {

    public OutboxEventEntity(String aggregateType, String aggregateId, String type, String payload) {
        this.aggregateType = aggregateType;
        this.aggregateId = aggregateId;
        this.type = type;
        this.payload = payload;
    }

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "aggregatetype", nullable = false, length = 255)
    @NotBlank
    @Size(max = 255)
    private String aggregateType;

    @Column(name = "aggregateid", nullable = false, length = 255)
    @NotBlank
    @Size(max = 255)
    private String aggregateId;

    @Column(name = "type", nullable = false, length = 255)
    @NotBlank
    @Size(max = 255)
    private String type;

    @Column(name = "payload", nullable = false)
    @NotBlank
    private String payload;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    /** Insertion order, assigned by the database (identity column). */
    @Column(name = "seq", insertable = false, updatable = false)
    private Long seq;
}
