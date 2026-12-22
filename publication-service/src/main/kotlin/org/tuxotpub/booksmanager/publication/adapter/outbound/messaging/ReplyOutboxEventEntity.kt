package org.tuxotpub.booksmanager.publication.adapter.outbound.messaging

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.LockModeType
import jakarta.persistence.Table
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.time.Instant
import java.util.UUID
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock

/**
 * Transactional outbox row of a saga reply (table `bm.reply_outbox`), written in the business transaction.
 * [OutboxRelay] sends the rows in `seq` order with a Kafka producer (no Debezium) to topic `publication.replies` and
 * deletes each one once Kafka has acknowledged it. `aggregateid` is the record key (the ISNI of the author the reply
 * is about), `type` the `eventType` header, `payload` the value.
 */
@Entity
@Table(name = "reply_outbox")
class ReplyOutboxEventEntity() {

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

    /** Insertion order, assigned by the database (identity column). */
    @Column(name = "seq", insertable = false, updatable = false)
    var seq: Long? = null
}

/** Spring Data repository of the saga reply outbox (`bm.reply_outbox`), delivered by [OutboxRelay]. */
interface ReplyOutboxJpaRepository : JpaRepository<ReplyOutboxEventEntity, UUID> {

    /**
     * The oldest undelivered row, locked until the transaction ends: the relays of the other instances wait for it (no
     * `SKIP LOCKED`, which would let them overtake it).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    fun findFirstByOrderBySeqAsc(): ReplyOutboxEventEntity?
}
