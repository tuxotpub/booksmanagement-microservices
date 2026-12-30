package org.tuxotpub.booksmanager.publication

import jakarta.validation.ConstraintViolationException
import java.nio.charset.StandardCharsets
import java.time.LocalDateTime
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.errors.TimeoutException
import org.assertj.core.api.Assertions.assertThat
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.containsInAnyOrder
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.equalTo
import org.hamcrest.Matchers.everyItem
import org.hamcrest.Matchers.greaterThanOrEqualTo
import org.hamcrest.Matchers.hasItem
import org.hamcrest.Matchers.hasSize
import org.hamcrest.Matchers.not
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.atLeast
import org.mockito.kotlin.reset
import org.mockito.kotlin.timeout
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.slf4j.MDC
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.support.SendResult
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.tuxotpub.booksmanager.common.logging.CorrelationIdFilter
import org.tuxotpub.booksmanager.publication.adapter.inbound.messaging.AuthorEventListener
import org.tuxotpub.booksmanager.publication.adapter.inbound.messaging.AuthorReplyListener
import org.tuxotpub.booksmanager.publication.adapter.inbound.messaging.EventRecords
import org.tuxotpub.booksmanager.publication.adapter.outbound.messaging.OutboxEventEntity
import org.tuxotpub.booksmanager.publication.adapter.outbound.messaging.OutboxJpaRepository
import org.tuxotpub.booksmanager.publication.adapter.outbound.messaging.OutboxRelay
import org.tuxotpub.booksmanager.publication.adapter.outbound.messaging.ReplyOutboxEventEntity
import org.tuxotpub.booksmanager.publication.adapter.outbound.messaging.ReplyOutboxJpaRepository
import org.tuxotpub.booksmanager.publication.adapter.outbound.persistence.PublicationEntity
import org.tuxotpub.booksmanager.publication.adapter.outbound.persistence.PublicationJpaRepository
import tools.jackson.core.JacksonException

/**
 * Full stack against the publication-service's own (H2) database, migrated by Flyway (db/migration) and seeded by data.sql.
 * Mutating tests use their own publications (own ISBNs) and author ISNIs from [isni] so the seed data stays intact.
 * There is no Kafka: author-service's events and replies are handed to the listener directly, the outbox relay sends
 * this service's replies to the mocked [KafkaTemplate] and doesn't run on its own ([relay] runs it). Debezium's side of
 * the outbox (`bm.outbox`) is checked through the rows written.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PublicationServiceIntegrationTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    private val librarian = jwt().authorities(SimpleGrantedAuthority("ROLE_LIBRARIAN"))

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    /** Records the outbox rows written (they are deleted again in the same transaction). */
    @MockitoSpyBean
    private lateinit var outboxRepository: OutboxJpaRepository

    /** Records the saga reply rows written (the relay deletes them once Kafka acknowledged them). */
    @MockitoSpyBean
    private lateinit var replyOutboxRepository: ReplyOutboxJpaRepository

    @Autowired
    private lateinit var authorEventListener: AuthorEventListener

    @Autowired
    private lateinit var authorReplyListener: AuthorReplyListener

    @Autowired
    private lateinit var outboxRelay: OutboxRelay

    @MockitoBean
    private lateinit var kafka: KafkaTemplate<String, String>

    @BeforeEach
    fun kafkaAcknowledgesEverySend() {
        reset(kafka)
        whenever(kafka.send(any<ProducerRecord<String, String>>()))
            .thenReturn(CompletableFuture.completedFuture<SendResult<String, String>>(null))
    }

    private companion object {
        /** ISNIs of the seeded authors 1 to 5 of author-service. */
        const val SEED_1 = "0000000121000016"
        const val SEED_2 = "0000000121000024"
        const val SEED_3 = "0000000121000032"
        const val SEED_4 = "0000000121000040"
        const val SEED_5 = "0000000121000059"

        /** An ISNI not used by the seed data, one per [n]. */
        fun isni(n: Int): String = "%016d".format(990_000_000_000L + n)
    }

    @Autowired
    private lateinit var publicationJpaRepository: PublicationJpaRepository

    @Test
    fun hibernateValidatesEntitiesBeforeWriting() {
        val e = assertThrows<ConstraintViolationException> {
            publicationJpaRepository.saveAndFlush(
                PublicationEntity().apply {
                    isbn =
                        "entity-validation"
                    title = "x".repeat(256)
                }
            )
        }
        assertThat(
            e.constraintViolations.map {
                it.propertyPath.toString()
            }
        ).containsExactly("title")
    }

    @Test
    fun seededPublicationHasItsAuthors() {
        mockMvc.perform(get("/api/books/isbn1"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.isbn", equalTo("isbn1")))
            .andExpect(jsonPath("$.id").doesNotExist())
            .andExpect(jsonPath("$.releaseDate", equalTo("01.07.2016")))
            .andExpect(jsonPath("$.authors[*].isni", contains(SEED_1, SEED_2, SEED_3)))
            .andExpect(jsonPath("$.authors[*].name", contains("name1", "name2", "name3")))
            .andExpect(jsonPath("$.authors[0].surname", equalTo("surname1")))
            .andExpect(jsonPath("$.authors[0].email", equalTo("surname1@test.com")))
            .andExpect(jsonPath("$.authors[*].status", everyItem(equalTo("CONFIRMED"))))
    }

    @Test
    fun findAllLoadsAuthors() {
        mockMvc.perform(get("/api/books"))
            .andExpect(status().isOk)
            .andExpect(
                jsonPath(
                    "$.content[?(@.isbn == 'isbn2')].authors[*].isni",
                    containsInAnyOrder(SEED_4, SEED_5)
                )
            )
            .andExpect(jsonPath("$.content[*].id").isEmpty)
    }

    @Test
    fun listsArePagedByIsbn() {
        // the ISBNs of author 1 are only in the seed data
        mockMvc.perform(get("/api/books/author/$SEED_1?page=1&size=2"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.content[*].isbn", contains("isbn4")))
            .andExpect(jsonPath("$.totalElements", equalTo(3)))
            .andExpect(jsonPath("$.totalPages", equalTo(2)))
        mockMvc.perform(get("/api/books/author/$SEED_1?page=0&size=2"))
            .andExpect(jsonPath("$.content[*].isbn", contains("isbn1", "isbn3")))
            .andExpect(
                jsonPath("$.content[0].authors[*].isni", containsInAnyOrder(SEED_1, SEED_2, SEED_3))
            )
        mockMvc.perform(get("/api/books?size=2"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.content", hasSize<Any>(2)))
            .andExpect(jsonPath("$.totalElements", greaterThanOrEqualTo(5)))
    }

    @Test
    fun listsAreSortedThenPagedByIsbn() {
        // release dates of author 1's seed publications: isbn1 2016, isbn3 2013, isbn4 2011
        mockMvc.perform(get("/api/books/author/$SEED_1?sort=releaseDate,desc"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.content[*].isbn", contains("isbn1", "isbn3", "isbn4")))
        mockMvc.perform(get("/api/books/author/$SEED_1?sort=releaseDate&page=1&size=2"))
            .andExpect(jsonPath("$.content[*].isbn", contains("isbn1")))
        mockMvc.perform(get("/api/books/author/$SEED_1?sort=title,desc"))
            .andExpect(jsonPath("$.content[*].isbn", contains("isbn4", "isbn3", "isbn1")))
        // no seed publication has a type: equal (null) values, so the ISBN decides
        mockMvc.perform(get("/api/books/author/$SEED_1?sort=type,desc"))
            .andExpect(jsonPath("$.content[*].isbn", contains("isbn1", "isbn3", "isbn4")))
        mockMvc.perform(get("/api/books?sort=isbn,desc&size=100"))
            .andExpect(status().isOk)
            .andExpect(
                jsonPath(
                    "$.content[?(@.isbn =~ /isbn[1-5]/)].isbn",
                    contains("isbn5", "isbn4", "isbn3", "isbn2", "isbn1")
                )
            )
    }

    @Test
    fun unknownSortIsBadRequest() {
        mockMvc.perform(get("/api/books?sort=id"))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field", equalTo("sort")))
    }

    @Test
    fun pageBeyondTheEndIsEmpty() {
        mockMvc.perform(get("/api/books/author/$SEED_1?page=1000000&size=100"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.content", hasSize<Any>(0)))
            .andExpect(jsonPath("$.totalElements", equalTo(3)))
    }

    @Test
    fun pageOutOfRangeIsBadRequest() {
        mockMvc.perform(get("/api/books?size=101"))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field", equalTo("size")))
    }

    @Test
    fun publicationsOfAnAuthorKeepTheirFullAuthorList() {
        mockMvc.perform(get("/api/books/author/$SEED_1"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.content[*].isbn", containsInAnyOrder("isbn1", "isbn3", "isbn4")))
            .andExpect(
                jsonPath(
                    "$.content[?(@.isbn == 'isbn1')].authors[*].isni",
                    containsInAnyOrder(SEED_1, SEED_2, SEED_3)
                )
            )
    }

    @Test
    fun createUpdateDelete() {
        val (a1, a2, a3) = listOf(isni(1), isni(2), isni(3)).sorted()
        mockMvc.perform(
            post(
                "/api/admin/books"
            ).with(librarian).contentType(MediaType.APPLICATION_JSON).content(
                """
                {"isbn":"crud-isbn","title":"t","description":"d","releaseDate":"02.01.2020",
                 "authors":[${ref(a1)},${ref(a2)}]}
                """
            )
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.authors[*].isni", containsInAnyOrder(a1, a2)))
            .andExpect(jsonPath("$.authors[*].name", everyItem(equalTo("n"))))
            // until confirmed
            .andExpect(jsonPath("$.authors[*].status", everyItem(equalTo("PENDING"))))
        val id = idOf("crud-isbn")
        assertThat(
            rows("select count(*) from bm.publication_author where publication_id = ?", id)
        ).isEqualTo(2L)

        // keep a2, drop a1, add a3
        mockMvc.perform(
            put("/api/admin/books").with(librarian).contentType(MediaType.APPLICATION_JSON).content(
                """
                {"isbn":"crud-isbn","title":"renamed","releaseDate":"02.01.2020",
                 "authors":[{"isni":"$a2","name":"ignored: kept","surname":"s","email":"e@test.com"},${ref(
                    a3,
                    "n3"
                )}]}
                """
            )
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.title", equalTo("renamed")))
            .andExpect(jsonPath("$.authors[*].isni", containsInAnyOrder(a2, a3)))
        mockMvc.perform(get("/api/books/crud-isbn"))
            .andExpect(jsonPath("$.authors[*].isni", contains(a2, a3)))
            // the stored copy of a2 stays
            .andExpect(jsonPath("$.authors[*].name", contains("n", "n3")))

        // audited (envers)
        assertThat(
            rows("select count(*) from bm_aud.publication_aud where id = ?", id)
        ).isEqualTo(2L)
        assertThat(
            rows(
                "select count(*) from bm_aud.publication_author_aud where revtype = 0 and publication_id = ?",
                id
            )
        )
            .isEqualTo(3L)

        mockMvc.perform(
            delete("/api/admin/books/crud-isbn").with(librarian)
        ).andExpect(status().isOk)
        mockMvc.perform(get("/api/books/crud-isbn")).andExpect(status().isNotFound)
        assertThat(
            rows("select count(*) from bm.publication_author where publication_id = ?", id)
        ).isZero()

        // outbox: one event per change of the author references, in commit order, keyed by the ISBN
        val created = """"isbn":"crud-isbn","title":"t","description":"d",""" +
            """"releaseDate":"2020-01-02","type":null"""
        val renamed = """"isbn":"crud-isbn","title":"renamed","description":null,""" +
            """"releaseDate":"2020-01-02","type":null"""
        assertThat(outboxPayloads("crud-isbn")).containsExactly(
            """{$created,"addedIsnis":["$a1","$a2"],"removedIsnis":[],"keptIsnis":[]}""",
            // renamed: the kept reference a2 gets the new details too
            """{$renamed,"addedIsnis":["$a3"],"removedIsnis":["$a1"],"keptIsnis":["$a2"]}""",
            """{$renamed,"addedIsnis":[],"removedIsnis":["$a2","$a3"],"keptIsnis":[]}"""
        )
        assertThat(outboxRows("crud-isbn")).allMatch {
            it.aggregateType == "publication" &&
                it.type == "PublicationAuthorsChanged"
        }
        assertThat(outboxRows(id.toString())).isEmpty() // the database id never leaves the service
        // deleted right after the insert: Debezium publishes them from the WAL
        assertThat(rows("select count(*) from bm.outbox")).isZero()
        assertThat(replyRows("crud-isbn")).isEmpty() // changes never go to the reply outbox
    }

    @Test
    fun auditTimestampsAreSetOnCreateAndUpdate() {
        val start = LocalDateTime.now().minusSeconds(1)
        val isbn = createPublication("timestamps-isbn")
        assertThat(timestamp("created_on", isbn)).isAfter(start)
        assertThat(timestamp("updated_on", isbn)).isAfter(start)

        val old = LocalDateTime.of(2000, 1, 1, 0, 0)
        jdbc.update(
            "update bm.publication set created_on = ?, updated_on = ? where isbn = ?",
            old,
            old,
            isbn
        )
        mockMvc.perform(
            put("/api/admin/books").with(librarian).contentType(MediaType.APPLICATION_JSON)
                .content("""{"isbn":"$isbn","title":"renamed","authors":[]}""")
        ).andExpect(status().isOk)
        assertThat(timestamp("created_on", isbn)).isEqualTo(old)
        assertThat(timestamp("updated_on", isbn)).isAfter(start)
    }

    @Test
    fun updateWithoutReferenceOrDetailChangeWritesNoOutboxEvent() {
        val isbn = createPublication("noevent-isbn", isni(4))
        fun update(title: String) = mockMvc.perform(
            put("/api/admin/books").with(librarian).contentType(MediaType.APPLICATION_JSON).content(
                """{"isbn":"$isbn","title":"$title","authors":[${ref(isni(4))}]}"""
            )
        ).andExpect(status().isOk)

        update("t")
        assertThat(outboxPayloads(isbn)).hasSize(1) // only the create

        update("renamed") // a changed detail is published for the kept references
        assertThat(outboxPayloads(isbn)).last().isEqualTo(
            """{"isbn":"$isbn","title":"renamed","description":null,"releaseDate":null,""" +
                """"type":null,"addedIsnis":[],"removedIsnis":[],"keptIsnis":["${isni(4)}"]}"""
        )
    }

    @Test
    fun authorEventsUpdateThePublicationsWithoutEcho() {
        val isbn = createPublication("sync-isbn", isni(5))
        val adding = isni(6)

        // author `adding` now lists this publication (and an unknown one), author isni(5) no longer does
        authorPublicationsChanged(adding, added = listOf(isbn, "unknown-isbn"))
        authorPublicationsChanged(isni(5), removed = listOf(isbn))
        authorPublicationsChanged(adding, added = listOf(isbn)) // redelivery

        mockMvc.perform(get("/api/books/$isbn"))
            .andExpect(jsonPath("$.authors[*].isni", contains(adding)))
            // author-service's details
            .andExpect(jsonPath("$.authors[0].name", equalTo("name $adding")))
            .andExpect(jsonPath("$.authors[0].email", equalTo("$adding@test.com")))
            // linked by the other side: confirmed
            .andExpect(jsonPath("$.authors[*].status", contains("CONFIRMED")))
        // only the create: synced changes are not published back
        assertThat(outboxPayloads(isbn)).hasSize(1)
        assertThat(replyRows(isni(5))).isEmpty() // removals need no reply

        // saga replies (reply outbox, keyed by the author's ISNI): confirm this publication (with its details), reject
        // the unknown one; redelivery confirms again
        val confirmed =
            "{\"isni\":\"$adding\",\"confirmedIsbns\":[\"$isbn\"]," +
                "\"publications\":[{\"isbn\":\"$isbn\",\"title\":\"t\"," +
                "\"description\":null,\"releaseDate\":null,\"type\":null}]}"
        assertThat(
            replyRows(adding).map {
                it.aggregateType to it.type to it.payload
            }
        ).containsExactly(
            "publication" to "AuthorPublicationsConfirmed" to confirmed,
            "publication" to "AuthorPublicationsRejected" to
                "{\"isni\":\"$adding\",\"rejectedIsbns\":[\"unknown-isbn\"]}",
            "publication" to "AuthorPublicationsConfirmed" to confirmed
        )

        // the author was renamed: the publication's copy follows
        authorPublicationsChanged(adding, kept = listOf(isbn), name = "renamed")
        mockMvc.perform(
            get("/api/books/$isbn")
        ).andExpect(jsonPath("$.authors[0].name", equalTo("renamed")))
    }

    @Test
    fun aMessageWithoutKeyIsUnparsable() {
        // not retried: the error handler dead-letters JacksonExceptions at once
        assertThrows<JacksonException> {
            authorEvent("AuthorPublicationsChanged", """{"addedIsbns":["isbn1"]}""")
        }
    }

    @Test
    fun theRelaySendsTheSagaRepliesToKafka() {
        val adding = isni(12)
        val isbn = createPublication("relay-isbn", isni(13))
        authorPublicationsChanged(adding, added = listOf(isbn, "unknown-relay-isbn"))
        val replies = replyRows(adding)
        assertThat(replies.map { it.type })
            .containsExactly("AuthorPublicationsConfirmed", "AuthorPublicationsRejected")

        relay()

        val sent = argumentCaptor<ProducerRecord<String, String>>()
        verify(kafka, atLeast(2)).send(sent.capture())
        val forAdding = sent.allValues.filter { it.key() == adding }
        assertThat(forAdding.map { it.topic() }).containsOnly("publication.replies")
        assertThat(forAdding.map { it.value() })
            .containsExactly(replies[0].payload, replies[1].payload)
        assertThat(
            forAdding.map {
                String(it.headers().lastHeader("eventType").value(), StandardCharsets.UTF_8)
            }
        ).containsExactly("AuthorPublicationsConfirmed", "AuthorPublicationsRejected")
        assertThat(rows("select count(*) from bm.reply_outbox where aggregateid = ?", adding))
            .isZero()
    }

    @Test
    fun anUnacknowledgedReplyStaysUntilTheNextRun() {
        val adding = isni(14)
        val isbn = createPublication("outage-isbn", isni(15))
        authorPublicationsChanged(adding, added = listOf(isbn))
        whenever(kafka.send(any<ProducerRecord<String, String>>()))
            .thenReturn(CompletableFuture.failedFuture(TimeoutException("down")))

        relay() // Kafka down: kept, in order

        assertThat(rows("select count(*) from bm.reply_outbox where aggregateid = ?", adding))
            .isEqualTo(1L)

        kafkaAcknowledgesEverySend() // back again
        relay()

        assertThat(rows("select count(*) from bm.reply_outbox where aggregateid = ?", adding))
            .isZero()
    }

    @Test
    fun rejectedAuthorsAreCompensated() {
        val isbn = createPublication("saga-isbn", isni(7), isni(8), isni(9))

        // author-service doesn't know 8 and 9: the compensation marks them as rejected (redelivery is a no-op)
        val rejection = """{"isbn":"$isbn","rejectedIsnis":["${isni(8)}","${isni(9)}"]}"""
        authorReply("PublicationAuthorsRejected", isbn, rejection)
        authorReply("PublicationAuthorsRejected", isbn, rejection)

        mockMvc.perform(get("/api/books/$isbn"))
            .andExpect(jsonPath("$.authors[*].isni", contains(isni(7), isni(8), isni(9))))
            .andExpect(jsonPath("$.authors[*].status", contains("PENDING", "REJECTED", "REJECTED")))
        // not a publication of the unknown author, but still of the others
        mockMvc.perform(get("/api/books/author/${isni(8)}"))
            .andExpect(jsonPath("$.content[*].isbn", not(hasItem(isbn))))
        mockMvc.perform(get("/api/books/author/${isni(7)}"))
            .andExpect(jsonPath("$.content[*].isbn", hasItem(isbn)))
        // only the create: compensation publishes nothing
        assertThat(outboxPayloads(isbn)).hasSize(1)
        assertThat(replyRows(isbn)).isEmpty()
        assertThat(
            rows(
                "select count(*) from bm_aud.publication_author_aud " +
                    "where revtype = 1 and status = 'REJECTED' and publication_id = ?",
                idOf(isbn)
            )
        ).isEqualTo(2L) // the status changes are audited
    }

    @Test
    fun duplicateIsbnIsConflict() {
        mockMvc.perform(
            post(
                "/api/admin/books"
            ).with(
                librarian
            ).contentType(
                MediaType.APPLICATION_JSON
            ).content("""{"isbn":"isbn1","title":"t","authors":[${ref(SEED_1)}]}""")
        )
            .andExpect(status().isConflict)
            .andExpect(
                jsonPath("$.detail", equalTo("A publication with ISBN isbn1 already exists."))
            )
    }

    @Test
    fun isbnIsRequired() {
        mockMvc.perform(
            post(
                "/api/admin/books"
            ).with(
                librarian
            ).contentType(
                MediaType.APPLICATION_JSON
            ).content("""{"title":"t","authors":[${ref("a1")}]}""")
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field", equalTo("isbn")))
            .andExpect(jsonPath("$.errors[0].message", equalTo("must not be blank")))
    }

    @Test
    fun idIsNotPartOfTheApi() {
        mockMvc.perform(
            post(
                "/api/admin/books"
            ).with(
                librarian
            ).contentType(
                MediaType.APPLICATION_JSON
            ).content("""{"id":1,"isbn":"with-id","title":"t"}""")
        ).andExpect(status().isBadRequest) // unknown property
    }

    @Test
    fun updateOfAnUnknownIsbnIsNotFound() {
        mockMvc.perform(
            put(
                "/api/admin/books"
            ).with(
                librarian
            ).contentType(
                MediaType.APPLICATION_JSON
            ).content("""{"isbn":"ghost-isbn","title":"t","authors":[${ref(SEED_1)}]}""")
        ).andExpect(status().isNotFound)
    }

    @Test
    fun aPublicationWithoutAuthorsIsAccepted() {
        mockMvc.perform(
            post("/api/admin/books").with(librarian).contentType(MediaType.APPLICATION_JSON)
                .content("""{"isbn":"no-authors","title":"t","authors":[]}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.authors.length()", equalTo(0)))
        mockMvc.perform(delete("/api/admin/books/no-authors").with(librarian))
            .andExpect(status().isOk)
    }

    @Test
    fun schemaIsMigratedByFlyway() {
        assertThat(
            jdbc.queryForList(
                "select version from bm.flyway_schema_history where type = 'SQL' and success order by installed_rank",
                String::class.java
            )
        ).containsExactly("1")
    }

    @Test
    fun openApiDocs() {
        mockMvc.perform(get("/v3/api-docs/catalog")).andExpect(status().isOk)
            .andExpect(jsonPath("$.paths['/api/books/author/{isni}']").exists())
            .andExpect(jsonPath("$.paths['/api/admin/books']").doesNotExist())
            .andExpect(jsonPath("$.components.schemas.PublicationDto.properties.id").doesNotExist())
            .andExpect(jsonPath("$.info.version").isNotEmpty)
            .andExpect(jsonPath("$.paths['/api/books/{isbn}'].get.security").doesNotExist())
            .andExpect(jsonPath("$.paths['/api/books/{isbn}'].get.responses['401']").doesNotExist())
        mockMvc.perform(get("/v3/api-docs/admin").with(librarian)).andExpect(status().isOk)
            .andExpect(jsonPath("$.paths['/api/books/{isbn}']").doesNotExist())
            .andExpect(jsonPath("$.components.securitySchemes.bearer-jwt.scheme").value("bearer"))
            .andExpect(jsonPath("$.paths['/api/admin/books'].put.security[0].bearer-jwt").exists())
            .andExpect(
                jsonPath(
                    "$.paths['/api/admin/books'].put.responses['401'].content['application/problem+json']"
                ).exists()
            )
            .andExpect(jsonPath("$.paths['/api/admin/books'].put.responses['400']").exists())
            .andExpect(
                jsonPath(
                    "$.paths['/api/admin/books/{isbn}'].delete.security[0].bearer-jwt"
                ).exists()
            )
    }

    @Test
    fun onlyLibrariansGetTheAdminApiDocs() {
        mockMvc.perform(get("/v3/api-docs/swagger-config")).andExpect(status().isOk)
        mockMvc.perform(get("/v3/api-docs/admin")).andExpect(status().isUnauthorized)
        mockMvc.perform(get("/v3/api-docs.yaml/admin")).andExpect(status().isUnauthorized)
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isUnauthorized)
        mockMvc.perform(get("/v3/api-docs/admin").with(jwt())).andExpect(status().isForbidden)
    }

    @Test
    fun confirmedReferencesAreNoLongerPending() {
        val (a10, a11) = listOf(isni(10), isni(11)).sorted()
        val isbn = createPublication("confirm-isbn", a10, a11)
        mockMvc.perform(get("/api/books/$isbn"))
            .andExpect(jsonPath("$.authors[*].status", contains("PENDING", "PENDING")))

        // the other service linked a10; a stale rejection of the confirmed a10 changes nothing
        val confirmation = """{"isbn":"$isbn","confirmedIsnis":["$a10"],""" +
            """"authors":[{"isni":"$a10","name":"Confirmed","surname":"S","email":"c@test.com"}]}"""
        authorReply("PublicationAuthorsConfirmed", isbn, confirmation)
        authorReply("PublicationAuthorsConfirmed", isbn, confirmation) // redelivery
        authorReply(
            "PublicationAuthorsRejected",
            isbn,
            """{"isbn":"$isbn","rejectedIsnis":["$a10"]}"""
        )

        mockMvc.perform(get("/api/books/$isbn"))
            .andExpect(jsonPath("$.authors[*].isni", contains(a10, a11)))
            .andExpect(jsonPath("$.authors[*].status", contains("CONFIRMED", "PENDING")))
            // author-service's details of a10
            .andExpect(jsonPath("$.authors[*].name", contains("Confirmed", "n")))
        assertThat(outboxPayloads(isbn)).hasSize(1) // only the create: replies are not answered
        assertThat(
            rows(
                "select count(*) from bm_aud.publication_author_aud " +
                    "where revtype = 1 and status = 'CONFIRMED' and publication_id = ?",
                idOf(isbn)
            )
        ).isEqualTo(1L) // the status change is audited
    }

    /** Creates a publication through the API; returns its ISBN. */
    private fun createPublication(isbn: String, vararg authorIsnis: String): String {
        val refs = authorIsnis.joinToString { ref(it) }
        mockMvc.perform(
            post("/api/admin/books").with(librarian).contentType(MediaType.APPLICATION_JSON)
                .content("""{"isbn":"$isbn","title":"t","authors":[$refs]}""")
        ).andExpect(status().isOk)
        return isbn
    }

    /** An author reference with the details [name], s, e@test.com as JSON. */
    private fun ref(isni: String, name: String = "n") =
        """{"isni":"$isni","name":"$name","surname":"s","email":"e@test.com"}"""

    private fun timestamp(column: String, isbn: String): LocalDateTime? = jdbc.queryForObject(
        "select $column from bm.publication where isbn = ?",
        LocalDateTime::class.java,
        isbn
    )

    /** Database id of the publication [isbn] (internal, for SQL checks only). */
    private fun idOf(isbn: String): Long = jdbc.queryForObject(
        "select id from bm.publication where isbn = ?",
        Long::class.java,
        isbn
    )!!

    /**
     * author-service's change (topic author.events): author [isni] (details [name], "surname <isni>",
     * "<isni>@test.com") added / removed references to the publications, or changed its details on the [kept] ones.
     */
    private fun authorPublicationsChanged(
        isni: String,
        added: List<String> = emptyList(),
        removed: List<String> = emptyList(),
        kept: List<String> = emptyList(),
        name: String = "name $isni"
    ) {
        fun json(list: List<String>) = list.joinToString(",", "[", "]") { "\"$it\"" }
        authorEvent(
            "AuthorPublicationsChanged",
            """{"isni":"$isni","name":"$name","surname":"surname $isni",""" +
                """"email":"$isni@test.com","addedIsbns":${json(added)},""" +
                """"removedIsbns":${json(removed)},"keptIsbns":${json(kept)}}"""
        )
    }

    private fun authorEvent(eventType: String, json: String) = authorEventListener.onMessage(
        record(AuthorEventListener.EVENTS_TOPIC, eventType, null, json)
    )

    /** A saga reply of author-service (topic author.replies, key = the publication's ISBN). */
    private fun authorReply(eventType: String, isbn: String, json: String) =
        authorReplyListener.onMessage(
            record(AuthorReplyListener.REPLIES_TOPIC, eventType, isbn, json)
        )

    private fun record(
        topic: String,
        eventType: String,
        key: String?,
        json: String
    ): ConsumerRecord<String, String> {
        val record = ConsumerRecord<String, String>(topic, 0, 0L, key, json)
        record.headers().add(
            EventRecords.EVENT_TYPE_HEADER,
            eventType.toByteArray(StandardCharsets.UTF_8)
        )
        return record
    }

    /** Runs the outbox relay once (all pending rows, also those of other tests). */
    private fun relay() {
        outboxRelay.relayPending()
    }

    @Test
    fun relaySendsEachReplyWithTheRowIdAsCorrelationId() {
        relay() // leftovers of other tests
        var correlationId: String? = null
        whenever(kafka.send(any<ProducerRecord<String, String>>())).thenAnswer {
            correlationId = MDC.get(CorrelationIdFilter.MDC_KEY)
            CompletableFuture.completedFuture<SendResult<String, String>>(null)
        }
        val row = replyOutboxRepository.saveAndFlush(
            ReplyOutboxEventEntity("publication", "isni-mdc", "AuthorPublicationsConfirmed", "{}")
        )

        relay()

        assertThat(correlationId).isEqualTo("outbox-${row.id}")
        assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull()
    }

    /** Every instance of the service runs a relay: the second one waits for the row the first one is sending. */
    @Test
    fun concurrentRelaysSendEachReplyOnce() {
        relay() // leftovers of other tests
        reset(kafka)
        val acknowledgement = CompletableFuture<SendResult<String, String>>()
        whenever(kafka.send(any<ProducerRecord<String, String>>())).thenReturn(acknowledgement)
        replyOutboxRepository.saveAndFlush(
            ReplyOutboxEventEntity("publication", "isni-relay", "AuthorPublicationsConfirmed", "{}")
        )

        val first = CompletableFuture.supplyAsync { outboxRelay.relayPending() }
        verify(kafka, timeout(5000)).send(any<ProducerRecord<String, String>>())
        val second = CompletableFuture.supplyAsync { outboxRelay.relayPending() }
        assertThrows<java.util.concurrent.TimeoutException> {
            second.get(300, TimeUnit.MILLISECONDS)
        }
        acknowledgement.complete(null)

        assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo(1)
        assertThat(second.get(5, TimeUnit.SECONDS)).isZero()
        verify(kafka, times(1)).send(any<ProducerRecord<String, String>>())
    }

    /** Saga reply rows inserted for [aggregateId] (the key: an ISNI), in insertion order. */
    private fun replyRows(aggregateId: String): List<ReplyOutboxEventEntity> {
        val captor = argumentCaptor<ReplyOutboxEventEntity>()
        verify(replyOutboxRepository, atLeast(0)).saveAndFlush(captor.capture())
        return captor.allValues.filter { it.aggregateId == aggregateId }
    }

    /** Outbox rows inserted for [aggregateId] (the Kafka key), in insertion order. */
    private fun outboxRows(aggregateId: String): List<OutboxEventEntity> {
        val captor = argumentCaptor<OutboxEventEntity>()
        verify(outboxRepository, atLeast(0)).saveAndFlush(captor.capture())
        return captor.allValues.filter { it.aggregateId == aggregateId }
    }

    private fun outboxPayloads(aggregateId: String): List<String?> = outboxRows(aggregateId).map {
        it.payload
    }

    @Test
    fun unknownProperty_is400WithoutParserInternals() {
        mockMvc.perform(
            post(
                "/api/admin/books"
            ).with(
                librarian
            ).contentType(MediaType.APPLICATION_JSON).content("""{"password":"x"}""")
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.detail", equalTo("Failed to read request")))
            .andExpect(content().string(not(containsString("jackson"))))
            .andExpect(content().string(not(containsString("password"))))
    }

    @Test
    fun errorResponseIsProblemWithTheCorrelationId() {
        mockMvc.perform(get("/api/books/no-such-isbn").header("X-Request-Id", "it-123"))
            .andExpect(status().isNotFound)
            .andExpect(header().string("X-Request-Id", "it-123"))
            .andExpect(jsonPath("$.correlationId", equalTo("it-123")))
            .andExpect(jsonPath("$.instance", equalTo("/api/books/no-such-isbn")))
    }

    @Test
    fun anonymousUsersCanReadButNotChange() {
        mockMvc.perform(get("/api/books/isbn1")).andExpect(status().isOk)
        mockMvc.perform(
            post(
                "/api/admin/books"
            ).contentType(MediaType.APPLICATION_JSON).content("""{"isbn":"anon","title":"t"}""")
        )
            .andExpect(status().isUnauthorized)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
        mockMvc.perform(delete("/api/admin/books/isbn1")).andExpect(status().isUnauthorized)
    }

    @Test
    fun signedInUsersWithoutTheLibrarianRoleCanOnlyRead() {
        val user = jwt().jwt { it.subject("someone") } // a valid token, but no realm role
        mockMvc.perform(get("/api/books/isbn1").with(user)).andExpect(status().isOk)
        mockMvc.perform(
            post("/api/admin/books").with(user).contentType(MediaType.APPLICATION_JSON)
                .content("""{"isbn":"not-mine","title":"t","authors":[${ref(SEED_1)}]}""")
        )
            .andExpect(status().isForbidden)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
        mockMvc.perform(
            put(
                "/api/admin/books"
            ).with(
                user
            ).contentType(
                MediaType.APPLICATION_JSON
            ).content("""{"isbn":"isbn2","title":"hacked"}""")
        ).andExpect(status().isForbidden)
        mockMvc.perform(delete("/api/admin/books/isbn1").with(user)).andExpect(status().isForbidden)
        mockMvc.perform(
            get("/api/books/isbn2")
        ).andExpect(jsonPath("$.title", not(equalTo("hacked"))))
    }

    private fun rows(sql: String, vararg args: Any): Long? =
        jdbc.queryForObject(sql, Long::class.java, *args)
}
