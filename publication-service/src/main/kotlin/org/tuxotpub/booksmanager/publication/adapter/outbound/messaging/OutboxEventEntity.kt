package org.tuxotpub.booksmanager.publication.adapter.outbound.messaging

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.time.Instant
import java.util.UUID
import org.springframework.data.jpa.repository.JpaRepository

/**
 * Transactional outbox row (table `bm.outbox`) of this service's changes, in the column layout Debezium's Outbox
 * Event Router expects. Debezium streams inserted rows to the Kafka topic `<aggregatetype>.events`
 * (`publication.events`), keyed by `aggregateid` (the publication's ISBN), with `type` as the `eventType` header and
 * `payload` as the (JSON string) value. Rows are deleted in the transaction that inserts them; only the WAL entry
 * matters. (The saga replies have their own table: [ReplyOutboxEventEntity].)
 */
@Entity
@Table(name = "outbox")
class OutboxEventEntity() {

    constructor(
        aggregateType: String,
        aggregateId: String,
        type: String,
        payload: String
    ) : this() {
        this.aggregateType = aggregateType
        this.aggregateId = aggregateId
        this.type = type
        this.payload = payload
    }

    @Id
    var id: UUID = UUID.randomUUID()

    @Column(name = "aggregatetype", nullable = false, length = 255)
    @field:NotBlank
    @field:Size(max = 255)
    var aggregateType: String? = null

    @Column(name = "aggregateid", nullable = false, length = 255)
    @field:NotBlank
    @field:Size(max = 255)
    var aggregateId: String? = null

    @Column(name = "type", nullable = false, length = 255)
    @field:NotBlank
    @field:Size(max = 255)
    var type: String? = null

    @Column(name = "payload", nullable = false)
    @field:NotBlank
    var payload: String? = null

    @Column(name = "created_at", nullable = false)
    var createdAt: Instant = Instant.now()
}

/** Spring Data repository of the outbox rows streamed by Debezium (`bm.outbox`). */
interface OutboxJpaRepository : JpaRepository<OutboxEventEntity, UUID>
