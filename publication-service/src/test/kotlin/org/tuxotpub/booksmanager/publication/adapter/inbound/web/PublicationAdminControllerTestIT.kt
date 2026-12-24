package org.tuxotpub.booksmanager.publication.adapter.inbound.web

import java.util.function.Consumer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.client.RestTestClient
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.TestTokens.LIBRARIAN
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.TestTokens.READER
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.TestTokens.allEqualTo
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.TestTokens.assertBodyLacks
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.TestTokens.bearer
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.TestTokens.containsExactly

/**
 * [PublicationAdminController] on a running server (random port) with the full application: security filter chain,
 * correlation filter, exception handlers, Jackson settings, Flyway-migrated H2 seeded by data.sql. Called over HTTP
 * with [RestTestClient]; the bearer tokens are decoded by the test `JwtDecoder` of [TestTokens.Config] (no Keycloak needed).
 * Mutating tests use their own publications (ISBNs `admin-it-…`) and delete them again, so the seed data stays
 * intact. The outbox rows are deleted in the same transaction (Debezium reads the WAL), so the outbox isn't checked
 * here (see PublicationServiceIntegrationTest).
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT
)
@AutoConfigureRestTestClient
@Import(TestTokens.Config::class)
class PublicationAdminControllerTestIT {

    @Autowired
    private lateinit var client: RestTestClient

    private companion object {
        const val ADMIN = PublicationAdminApi.PATH
        const val CATALOG = PublicationCatalogApi.PATH

        /** ISNIs of the seeded authors 1 and 2 of author-service. */
        const val SEED_1 = "0000000121000016"
        const val SEED_2 = "0000000121000024"

        /** An author reference with details as JSON. */
        fun ref(isni: String) =
            """{"isni":"$isni","name":"Name $isni","surname":"admin-it","email":"$isni@admin-it.test"}"""

        fun publication(
            isbn: String,
            title: String = "t",
            vararg authorIsnis: String = arrayOf(SEED_1)
        ): String {
            val refs = authorIsnis.joinToString(",") { ref(it) }
            return """{"isbn":"$isbn","title":"$title","description":"d",""" +
                """"releaseDate":"24.12.2020","type":"BOOK","authors":[$refs]}"""
        }
    }

    private fun post(token: String?, body: String): ResponseSpec = client.post().uri(
        ADMIN
    ).headers(bearerOrNone(token)).contentType(MediaType.APPLICATION_JSON).body(body).exchange()

    private fun put(token: String?, body: String): ResponseSpec = client.put().uri(
        ADMIN
    ).headers(bearerOrNone(token)).contentType(MediaType.APPLICATION_JSON).body(body).exchange()

    private fun delete(token: String?, isbn: String): ResponseSpec =
        client.delete().uri("$ADMIN/{isbn}", isbn).headers(bearerOrNone(token)).exchange()

    private fun getPublication(isbn: String): ResponseSpec =
        client.get().uri("$CATALOG/{isbn}", isbn).exchange()

    /** `Authorization: Bearer <token>`, or no header for `null` (anonymous). */
    private fun bearerOrNone(token: String?): Consumer<HttpHeaders> =
        token?.let { bearer(it) } ?: Consumer { }

    // ----- save (POST) -----

    @Test
    fun save_createsThePublicationWithPendingReferences() {
        val isbn = "admin-it-save"
        post(LIBRARIAN, publication(isbn, "created", SEED_1, SEED_2))
            .expectStatus().isOk
            .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
            .expectBody()
            .jsonPath("$.isbn").isEqualTo(isbn)
            .jsonPath("$.title").isEqualTo("created")
            .jsonPath("$.description").isEqualTo("d")
            .jsonPath("$.releaseDate").isEqualTo("24.12.2020")
            .jsonPath("$.type").isEqualTo("BOOK")
            .jsonPath("$.id").doesNotExist()
            .jsonPath("$.authors[*].isni").value(containsExactly(SEED_1, SEED_2))
            .jsonPath("$.authors[*].status").value(allEqualTo("PENDING"))

        getPublication(isbn)
            .expectStatus().isOk
            .expectBody().jsonPath("$.title").isEqualTo("created")

        deletePublication(isbn)
    }

    @Test
    fun save_trimsText() {
        val isbn = "admin-it-trim"
        post(
            LIBRARIAN,
            """{"isbn":"  $isbn ","title":"  padded ","authors":[""" +
                """{"isni":" $SEED_1 ","name":" Padded ","surname":"s",""" +
                """"email":"e@admin-it.test"},{"isni":"$SEED_2","name":"N2",""" +
                """"surname":"s","email":"e@admin-it.test","status":"CONFIRMED"}]}"""
        )
            .expectStatus().isOk
            .expectBody()
            .jsonPath("$.isbn").isEqualTo(isbn)
            .jsonPath("$.title").isEqualTo("padded")
            .jsonPath("$.authors[*].isni").value(containsExactly(SEED_1, SEED_2))
            .jsonPath("$.authors[*].name").value(containsExactly("Padded", "N2"))
            // a status sent by the client is ignored
            .jsonPath("$.authors[*].status").value(allEqualTo("PENDING"))

        deletePublication(isbn)
    }

    @Test
    fun save_duplicateReferences_isBadRequest() {
        post(LIBRARIAN, publication("admin-it-dup-refs", "t", SEED_1, SEED_1))
            .expectStatus().isBadRequest
            .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
            .expectBody()
            .jsonPath("$.errors[0].field").isEqualTo("authors")
            .jsonPath("$.errors[0].message").isEqualTo("must not contain the same ISNI twice")
    }

    @Test
    fun save_existingIsbn_isConflict() {
        post(LIBRARIAN, publication("isbn1"))
            .expectStatus().isEqualTo(409)
            .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
            .expectBody().jsonPath(
                "$.detail"
            ).isEqualTo("A publication with ISBN isbn1 already exists.")
    }

    @Test
    fun save_withoutIsbn_isBadRequest() {
        post(LIBRARIAN, """{"title":"t","authors":[${ref(SEED_1)}]}""")
            .expectStatus().isBadRequest
            .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
            .expectBody()
            .jsonPath("$.errors[0].field").isEqualTo("isbn")
            .jsonPath("$.errors[0].message").isEqualTo("must not be blank")
    }

    @Test
    fun save_withoutAuthors_createsThePublication() {
        val isbn = "admin-it-no-authors"
        post(LIBRARIAN, """{"isbn":"$isbn","title":"t","authors":[]}""")
            .expectStatus().isOk
            .expectBody().jsonPath("$.authors.length()").isEqualTo(0)
        getPublication(isbn).expectStatus().isOk

        deletePublication(isbn)
    }

    @Test
    fun save_blankAuthorReference_isBadRequest() {
        post(
            LIBRARIAN,
            """{"isbn":"admin-it-blank-ref","title":"t","authors":[{"isni":" ","name":"n","surname":"s","email":"e@admin-it.test"}]}"""
        )
            .expectStatus().isBadRequest
            .expectBody().jsonPath("$.errors[0].field").isEqualTo("authors[0].isni")
    }

    @Test
    fun save_tooLongField_isBadRequestWithoutTheValue() {
        val longTitle = "x".repeat(MAX_LENGTH + 1)
        val response = post(
            LIBRARIAN,
            publication("admin-it-long", longTitle)
        ).expectStatus().isBadRequest
        response.expectBody().jsonPath("$.errors[0].field").isEqualTo("title")
        response.assertBodyLacks(longTitle)
    }

    @Test
    fun save_invalidReleaseDate_isBadRequest() {
        post(
            LIBRARIAN,
            """{"isbn":"admin-it-date","title":"t","releaseDate":"2020-12-24","authors":[${ref(
                SEED_1
            )}]}"""
        )
            .expectStatus().isBadRequest
            .expectBody().jsonPath("$.detail").isEqualTo("Failed to read request")
    }

    @Test
    fun save_unknownProperty_isBadRequestWithoutParserInternals() {
        val response = post(
            LIBRARIAN,
            """{"id":1,"isbn":"admin-it-id","title":"t","authors":[${ref(SEED_1)}]}"""
        )
            .expectStatus().isBadRequest
        response.expectBody().jsonPath("$.detail").isEqualTo("Failed to read request")
        response.assertBodyLacks("jackson")
    }

    @Test
    fun save_otherContentType_isUnsupported() {
        client.post().uri(
            ADMIN
        ).headers(bearer(LIBRARIAN)).contentType(MediaType.TEXT_PLAIN).body("x").exchange()
            .expectStatus().isEqualTo(415)
    }

    // ----- update (PUT) -----

    @Test
    fun update_changesThePublicationAndMergesTheReferences() {
        val isbn = "admin-it-update"
        post(LIBRARIAN, publication(isbn, "before", SEED_1)).expectStatus().isOk

        put(LIBRARIAN, publication(isbn, "after", SEED_1, SEED_2))
            .expectStatus().isOk
            .expectBody()
            .jsonPath("$.isbn").isEqualTo(isbn)
            .jsonPath("$.title").isEqualTo("after")
            .jsonPath("$.authors[*].isni").value(containsExactly(SEED_1, SEED_2))

        put(LIBRARIAN, publication(isbn, "after", SEED_2))
            .expectStatus().isOk
            .expectBody().jsonPath("$.authors[*].isni").value(containsExactly(SEED_2))

        getPublication(isbn)
            .expectBody()
            .jsonPath("$.title").isEqualTo("after")
            .jsonPath("$.authors[*].isni").value(containsExactly(SEED_2))

        deletePublication(isbn)
    }

    @Test
    fun update_unknownIsbn_isNotFound() {
        put(LIBRARIAN, publication("admin-it-ghost"))
            .expectStatus().isNotFound
            .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
            .expectBody().jsonPath(
                "$.detail"
            ).isEqualTo("Publication with ISBN admin-it-ghost not found")
    }

    @Test
    fun update_invalidBody_isBadRequest() {
        put(LIBRARIAN, """{"isbn":"isbn1","title":"","authors":[${ref(SEED_1)}]}""")
            .expectStatus().isBadRequest
            .expectBody().jsonPath("$.errors[0].field").isEqualTo("title")
        getPublication("isbn1").expectBody().jsonPath("$.title").isEqualTo("title1")
    }

    // ----- deleteByIsbn (DELETE) -----

    @Test
    fun deleteByIsbn_removesThePublication() {
        val isbn = "admin-it-delete"
        post(LIBRARIAN, publication(isbn)).expectStatus().isOk

        val body = delete(LIBRARIAN, isbn)
            .expectStatus().isOk
            .expectBody(String::class.java).returnResult().responseBody
        assertThat(body).isEqualTo("true")

        getPublication(isbn).expectStatus().isNotFound
    }

    @Test
    fun deleteByIsbn_unknown_isNotFound() {
        client.delete().uri(
            "$ADMIN/admin-it-ghost"
        ).headers(bearer(LIBRARIAN)).header("X-Request-Id", "admin-it-1").exchange()
            .expectStatus().isNotFound
            .expectHeader().valueEquals("X-Request-Id", "admin-it-1")
            .expectBody()
            .jsonPath("$.correlationId").isEqualTo("admin-it-1")
            .jsonPath("$.instance").isEqualTo("$ADMIN/admin-it-ghost")
    }

    // ----- security -----

    @Test
    fun anonymousRequests_areUnauthorized() {
        post(null, publication("admin-it-anon"))
            .expectStatus().isUnauthorized
            .expectHeader().value(HttpHeaders.WWW_AUTHENTICATE) {
                assertThat(it).startsWith("Bearer")
            }
            .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        put(null, publication("isbn1", "hacked")).expectStatus().isUnauthorized
        delete(null, "isbn1").expectStatus().isUnauthorized

        getPublication("admin-it-anon").expectStatus().isNotFound
        getPublication("isbn1").expectBody().jsonPath("$.title").isEqualTo("title1")
    }

    @Test
    fun signedInUsersWithoutTheLibrarianRole_areForbidden() {
        post(READER, publication("admin-it-reader"))
            .expectStatus().isForbidden
            .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        put(READER, publication("isbn1", "hacked")).expectStatus().isForbidden
        delete(READER, "isbn1").expectStatus().isForbidden

        getPublication("admin-it-reader").expectStatus().isNotFound
        getPublication("isbn1").expectBody().jsonPath("$.title").isEqualTo("title1")
    }

    @Test
    fun anInvalidToken_isUnauthorized() {
        delete("not-a-jwt", "isbn1")
            .expectStatus().isUnauthorized
            .expectHeader().value(HttpHeaders.WWW_AUTHENTICATE) {
                assertThat(it).contains("invalid_token")
            }
    }

    private fun deletePublication(isbn: String) {
        delete(LIBRARIAN, isbn).expectStatus().isOk
    }
}
