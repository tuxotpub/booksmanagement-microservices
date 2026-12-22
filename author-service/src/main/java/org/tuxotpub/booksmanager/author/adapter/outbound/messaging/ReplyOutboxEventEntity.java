package org.tuxotpub.booksmanager.author.adapter.outbound.messaging;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Transactional outbox row of a saga reply (table {@code bm.reply_outbox}), written in the business
 * transaction. {@link OutboxRelay} sends the rows in {@code seq} order with a Kafka producer (no
 * Debezium) to topic {@code author.replies} and deletes each one once Kafka has acknowledged it.
 * {@code aggregateid} is the record key (the ISBN of the publication the reply is about), {@code
 * type} the {@code eventType} header, {@code payload} the value.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "reply_outbox")
public class ReplyOutboxEventEntity {

  /** Creates an outbox row for a saga reply about the given aggregate. */
  public ReplyOutboxEventEntity(
      String aggregateType, String aggregateId, String type, String payload) {
    this.aggregateType = aggregateType;
    this.aggregateId = aggregateId;
    this.type = type;
    this.payload = payload;
  }

  @Id private UUID id = UUID.randomUUID();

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
