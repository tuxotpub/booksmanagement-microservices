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
 * Transactional outbox row (table {@code bm.outbox}) of this service's changes, in the column
 * layout Debezium's Outbox Event Router expects. Debezium streams inserted rows to the Kafka topic
 * {@code <aggregatetype>.events} ({@code author.events}), keyed by {@code aggregateid} (the
 * author's ISNI), with {@code type} as the {@code eventType} header and {@code payload} as the
 * (JSON string) value. Rows are deleted in the transaction that inserts them; only the WAL entry
 * matters. (The saga replies have their own table: {@link ReplyOutboxEventEntity}.)
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "outbox")
public class OutboxEventEntity {

  /** Creates an outbox row for an event of the given aggregate. */
  public OutboxEventEntity(String aggregateType, String aggregateId, String type, String payload) {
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
}
