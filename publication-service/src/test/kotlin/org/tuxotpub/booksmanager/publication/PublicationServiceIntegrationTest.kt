package org.tuxotpub.booksmanager.publication

import io.grpc.ManagedChannel
import io.grpc.Status
import io.grpc.StatusRuntimeException
import io.grpc.inprocess.InProcessChannelBuilder
import jakarta.validation.ConstraintViolationException
import org.assertj.core.api.Assertions.assertThat
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.containsInAnyOrder
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.equalTo
import org.hamcrest.Matchers.everyItem
import org.hamcrest.Matchers.greaterThanOrEqualTo
import org.hamcrest.Matchers.hasSize
import org.hamcrest.Matchers.not
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.atLeast
import org.mockito.kotlin.verify
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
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
import org.tuxotpub.booksmanager.grpc.publication.v1.ApplyAuthorPublicationsChangedRequest
import org.tuxotpub.booksmanager.grpc.publication.v1.ApplyAuthorPublicationsChangedResponse
import org.tuxotpub.booksmanager.grpc.publication.v1.AuthorDetails
import org.tuxotpub.booksmanager.grpc.publication.v1.AuthorSyncGrpc
import org.tuxotpub.booksmanager.grpc.publication.v1.ConfirmPublicationAuthorsRequest
import org.tuxotpub.booksmanager.grpc.publication.v1.RejectPublicationAuthorsRequest
import org.tuxotpub.booksmanager.publication.adapter.outbound.messaging.OutboxEventEntity
import org.tuxotpub.booksmanager.publication.adapter.outbound.messaging.OutboxJpaRepository
import org.tuxotpub.booksmanager.publication.adapter.outbound.persistence.PublicationEntity
import org.tuxotpub.booksmanager.publication.adapter.outbound.persistence.PublicationJpaRepository

/** Name of the in-process gRPC server the test starts next to the network one. */
private const val GRPC_SERVER = "publication-service-it"

/**
 * Full stack against the publication-service's own (H2) database, migrated by Flyway (db/migration) and seeded by data.sql.
 * Mutating tests use their own publications (own ISBNs) and author ISNIs from [isni] so the seed data stays intact.
 * author-service's saga calls go through the real gRPC server, reached in-process (the network server binds a random
 * port, so the test doesn't need 9090).
 */
@SpringBootTest(
    properties = ["spring.grpc.server.port=0", "spring.grpc.server.inprocess.name=$GRPC_SERVER"]
)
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

    private val channel: ManagedChannel = InProcessChannelBuilder.forName(
        GRPC_SERVER
    ).directExecutor().build()

    /** author-service's view of this service. */
    private val authorSync: AuthorSyncGrpc.AuthorSyncBlockingStub = AuthorSyncGrpc.newBlockingStub(
        channel
    )

    @AfterEach
    fun closeChannel() {
        channel.shutdownNow()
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
    fun anUnknownSortIsABadRequest() {
        mockMvc.perform(get("/api/books?sort=id"))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field", equalTo("sort")))
    }

    @Test
    fun aPageBeyondTheEndIsEmpty() {
        mockMvc.perform(get("/api/books/author/$SEED_1?page=1000000&size=100"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.content", hasSize<Any>(0)))
            .andExpect(jsonPath("$.totalElements", equalTo(3)))
    }

    @Test
    fun aPageOutOfRangeIsABadRequest() {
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
        // deleted right after the insert
        assertThat(rows("select count(*) from bm.outbox")).isZero()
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
    fun authorCallsUpdateThePublicationsWithoutEcho() {
        val isbn = createPublication("sync-isbn", isni(5))
        val adding = isni(6)

        // author `adding` now lists this publication (and an unknown one), author isni(5) no longer does
        val reply = authorPublicationsChanged(adding, added = listOf(isbn, "unknown-isbn"))
        authorPublicationsChanged(isni(5), removed = listOf(isbn))
        val retried = authorPublicationsChanged(adding, added = listOf(isbn)) // the caller's retry

        mockMvc.perform(get("/api/books/$isbn"))
            .andExpect(jsonPath("$.authors[*].isni", contains(adding)))
            // author-service's details
            .andExpect(jsonPath("$.authors[0].name", equalTo("name $adding")))
            .andExpect(jsonPath("$.authors[0].email", equalTo("$adding@test.com")))
            // linked by the other side: confirmed
            .andExpect(jsonPath("$.authors[*].status", contains("CONFIRMED")))
        // only the create: synced changes are not published back
        assertThat(outboxPayloads(isbn)).hasSize(1)
        assertThat(outboxRows(adding)).isEmpty() // the saga replies are the answers of the calls

        // saga reply: confirm this publication, reject the unknown one; a retry confirms again
        assertThat(reply.confirmedIsbnsList).containsExactly(isbn)
        assertThat(reply.rejectedIsbnsList).containsExactly("unknown-isbn")
        assertThat(
            reply.confirmedPublicationsList.map {
                it.isbn to it.title
            }
        ).containsExactly(isbn to "t")
        assertThat(retried.confirmedIsbnsList).containsExactly(isbn)
        assertThat(retried.rejectedIsbnsList).isEmpty()

        // the author was renamed: the publication's copy follows
        authorPublicationsChanged(adding, kept = listOf(isbn), name = "renamed")
        mockMvc.perform(
            get("/api/books/$isbn")
        ).andExpect(jsonPath("$.authors[0].name", equalTo("renamed")))
    }

    @Test
    fun aCallWithoutKeyIsAnInvalidArgument() {
        val e =
            assertThrows<StatusRuntimeException> {
                authorPublicationsChanged("", added = listOf("isbn1"))
            }
        assertThat(e.status.code).isEqualTo(Status.Code.INVALID_ARGUMENT)
        assertThat(e.status.description).isEqualTo("isni is required.")
    }

    @Test
    fun rejectedAuthorsAreCompensated() {
        val isbn = createPublication("saga-isbn", isni(7), isni(8), isni(9))

        // author-service doesn't know 8 and 9: compensating transaction removes them (redelivery is a no-op)
        val rejection = RejectPublicationAuthorsRequest.newBuilder().setIsbn(
            isbn
        ).addIsnis(isni(8)).addIsnis(isni(9)).build()
        authorSync.rejectPublicationAuthors(rejection)
        authorSync.rejectPublicationAuthors(rejection)

        mockMvc.perform(get("/api/books/$isbn"))
            .andExpect(jsonPath("$.authors[*].isni", contains(isni(7))))
        // only the create: compensation publishes nothing
        assertThat(outboxPayloads(isbn)).hasSize(1)
        assertThat(
            rows(
                "select count(*) from bm_aud.publication_author_aud where revtype = 2 and id in " +
                    "(select id from bm_aud.publication_author_aud where publication_id = ?)",
                idOf(isbn)
            )
        ).isEqualTo(2L)
    }

    @Test
    fun duplicateIsbnIsAConflict() {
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
    fun anAuthorIsRequired() {
        mockMvc.perform(
            post(
                "/api/admin/books"
            ).with(
                librarian
            ).contentType(
                MediaType.APPLICATION_JSON
            ).content("""{"isbn":"no-authors","title":"t","authors":[]}""")
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.detail", equalTo("authors: must not be empty")))
    }

    @Test
    fun schemaIsMigratedByFlyway() {
        assertThat(
            jdbc.queryForList(
                "select version from bm.flyway_schema_history where type = 'SQL' and success order by installed_rank",
                String::class.java
            )
        ).containsExactly("1", "2", "3", "4")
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
        val confirmation = ConfirmPublicationAuthorsRequest.newBuilder().setIsbn(isbn).addIsnis(a10)
            .addAuthors(
                AuthorDetails.newBuilder().setIsni(
                    a10
                ).setName("Confirmed").setSurname("S").setEmail("c@test.com")
            )
            .build()
        authorSync.confirmPublicationAuthors(confirmation)
        authorSync.confirmPublicationAuthors(confirmation) // the caller's retry
        authorSync.rejectPublicationAuthors(
            RejectPublicationAuthorsRequest.newBuilder().setIsbn(isbn).addIsnis(a10).build()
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

    /** Database id of the publication [isbn] (internal, for SQL checks only). */
    private fun idOf(isbn: String): Long = jdbc.queryForObject(
        "select id from bm.publication where isbn = ?",
        Long::class.java,
        isbn
    )!!

    /**
     * author-service's saga call: author [isni] (details [name], "surname <isni>", "<isni>@test.com") added / removed
     * references to the publications, or changed its details on the [kept] ones.
     */
    private fun authorPublicationsChanged(
        isni: String,
        added: List<String> = emptyList(),
        removed: List<String> = emptyList(),
        kept: List<String> = emptyList(),
        name: String = "name $isni"
    ): ApplyAuthorPublicationsChangedResponse = authorSync.applyAuthorPublicationsChanged(
        ApplyAuthorPublicationsChangedRequest.newBuilder().setIsni(isni)
            .addAllAddedIsbns(added).addAllRemovedIsbns(removed).addAllKeptIsbns(kept)
            .setAuthor(
                AuthorDetails.newBuilder().setIsni(
                    isni
                ).setName(name).setSurname("surname $isni").setEmail("$isni@test.com")
            )
            .build()
    )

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
    fun errorResponseIsAProblemWithTheCorrelationId() {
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
