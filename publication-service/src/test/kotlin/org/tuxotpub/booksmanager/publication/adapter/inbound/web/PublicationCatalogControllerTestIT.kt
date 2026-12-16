package org.tuxotpub.booksmanager.publication.adapter.inbound.web

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.client.RestTestClient
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.TestTokens.allEqualTo
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.TestTokens.assertBodyLacks
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.TestTokens.atLeast
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.TestTokens.bearer
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.TestTokens.containsExactly

/**
 * [PublicationCatalogController] on a running server (random port) with the full application: security filter chain,
 * correlation filter, exception handlers, Jackson settings, Flyway-migrated H2 seeded by data.sql. Called over HTTP
 * with [RestTestClient]. Read only: relies on the seed publications isbn1–isbn5 only, so publications created by
 * other tests don't matter. Every request is anonymous unless stated otherwise: the catalog is public. The gRPC
 * server binds a random port (not 9090).
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["spring.grpc.server.port=0"]
)
@AutoConfigureRestTestClient
@Import(TestTokens.Config::class)
class PublicationCatalogControllerTestIT {

    @Autowired
    private lateinit var client: RestTestClient

    private companion object {
        const val CATALOG = PublicationCatalogApi.PATH

        /** ISNIs of the seeded authors 1 to 5 of author-service. */
        const val SEED_1 = "0000000121000016"
        const val SEED_2 = "0000000121000024"
        const val SEED_3 = "0000000121000032"
        const val SEED_4 = "0000000121000040"
        const val SEED_5 = "0000000121000059"

        /** JSON path of the ISBNs of the seed publications in a page (other tests add their own publications). */
        const val SEED_ISBNS = "$.content[?(@.isbn =~ /isbn[1-5]/)].isbn"
    }

    private fun get(uri: String): RestTestClient.ResponseSpec = client.get().uri(uri).exchange()

    @Test
    fun findByIsbn_returnsThePublicationWithItsAuthors() {
        get("$CATALOG/isbn1")
            .expectStatus().isOk
            .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
            .expectBody()
            .jsonPath("$.isbn").isEqualTo("isbn1")
            .jsonPath("$.title").isEqualTo("title1")
            .jsonPath("$.description").isEqualTo("desc1")
            .jsonPath("$.releaseDate").isEqualTo("01.07.2016")
            .jsonPath("$.id").doesNotExist()
            .jsonPath("$.authors[*].isni").value(containsExactly(SEED_1, SEED_2, SEED_3))
            .jsonPath("$.authors[*].name").value(containsExactly("name1", "name2", "name3"))
            .jsonPath("$.authors[0].email").isEqualTo("surname1@test.com")
            .jsonPath("$.authors[*].status").value(allEqualTo("CONFIRMED"))
    }

    @Test
    fun findByIsbn_isPublicForSignedInUsersToo() {
        client.get().uri("$CATALOG/isbn2").headers(bearer(TestTokens.READER)).exchange()
            .expectStatus().isOk
            .expectBody().jsonPath("$.authors[*].isni").value(containsExactly(SEED_4, SEED_5))
    }

    @Test
    fun findByIsbn_unknown_isANotFoundProblem() {
        client.get().uri("$CATALOG/no-such-isbn").header("X-Request-Id", "catalog-it-1").exchange()
            .expectStatus().isNotFound
            .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
            .expectHeader().valueEquals("X-Request-Id", "catalog-it-1")
            .expectBody()
            .jsonPath("$.status").isEqualTo(404)
            .jsonPath("$.detail").isEqualTo("Publication with ISBN no-such-isbn not found")
            .jsonPath("$.instance").isEqualTo("$CATALOG/no-such-isbn")
            .jsonPath("$.correlationId").isEqualTo("catalog-it-1")
    }

    @Test
    fun findByIsbn_tooLong_isABadRequest() {
        get("$CATALOG/${"x".repeat(MAX_LENGTH + 1)}")
            .expectStatus().isBadRequest
            .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
    }

    @Test
    fun findAll_withoutParameters_isTheFirstPageOrderedByIsbn() {
        get(CATALOG)
            .expectStatus().isOk
            .expectBody()
            .jsonPath("$.page").isEqualTo(0)
            .jsonPath("$.size").isEqualTo(20)
            .jsonPath("$.totalElements").value(atLeast(5))
            .jsonPath(
                SEED_ISBNS
            ).value(containsExactly("isbn1", "isbn2", "isbn3", "isbn4", "isbn5"))
            .jsonPath(
                "$.content[?(@.isbn == 'isbn4')].authors[*].isni"
            ).value(containsExactly(SEED_1))
            .jsonPath("$.content[*].id").isEmpty()
    }

    @Test
    fun findAll_isSortedByReleaseDate() {
        get("$CATALOG?sort=releaseDate,desc&size=100")
            .expectStatus().isOk
            .expectBody().jsonPath(
                SEED_ISBNS
            ).value(containsExactly("isbn1", "isbn5", "isbn2", "isbn3", "isbn4"))
        get("$CATALOG?sort=title,asc&size=100")
            .expectStatus().isOk
            .expectBody().jsonPath(
                SEED_ISBNS
            ).value(containsExactly("isbn1", "isbn2", "isbn3", "isbn4", "isbn5"))
    }

    @Test
    fun findAll_beyondTheLastPage_isEmpty() {
        get("$CATALOG?page=1000000&size=100")
            .expectStatus().isOk
            .expectBody().jsonPath("$.content").isEmpty()
    }

    @Test
    fun findAll_unknownSort_isABadRequest() {
        get("$CATALOG?sort=id")
            .expectStatus().isBadRequest
            .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
            .expectBody().jsonPath("$.errors[0].field").isEqualTo("sort")
    }

    @Test
    fun findAll_pageParametersOutOfRange_areABadRequest() {
        get("$CATALOG?size=101")
            .expectStatus().isBadRequest
            .expectBody().jsonPath("$.errors[0].field").isEqualTo("size")
        get("$CATALOG?size=0")
            .expectStatus().isBadRequest
            .expectBody().jsonPath("$.errors[0].field").isEqualTo("size")
        get("$CATALOG?page=-1")
            .expectStatus().isBadRequest
            .expectBody().jsonPath("$.errors[0].field").isEqualTo("page")
    }

    @Test
    fun findAll_nonNumericPage_isABadRequestWithoutTheValue() {
        get("$CATALOG?page=abc")
            .expectStatus().isBadRequest
            .assertBodyLacks("abc")
    }

    @Test
    fun findByAuthorIsni_returnsThePagedPublicationsOfTheAuthor() {
        get("$CATALOG/author/$SEED_1?size=2")
            .expectStatus().isOk
            .expectBody()
            .jsonPath("$.content[*].isbn").value(containsExactly("isbn1", "isbn3"))
            // the full author list of each publication, not only the requested author
            .jsonPath("$.content[0].authors[*].isni").value(containsExactly(SEED_1, SEED_2, SEED_3))
            .jsonPath("$.totalElements").isEqualTo(3)
            .jsonPath("$.totalPages").isEqualTo(2)
        get("$CATALOG/author/$SEED_1?page=1&size=2")
            .expectStatus().isOk
            .expectBody().jsonPath("$.content[*].isbn").value(containsExactly("isbn4"))
    }

    @Test
    fun findByAuthorIsni_isSorted() {
        get("$CATALOG/author/$SEED_1?sort=releaseDate")
            .expectStatus().isOk
            .expectBody().jsonPath(
                "$.content[*].isbn"
            ).value(containsExactly("isbn4", "isbn3", "isbn1"))
    }

    @Test
    fun findByAuthorIsni_unknownAuthor_isAnEmptyPage() {
        get("$CATALOG/author/no-such-isni")
            .expectStatus().isOk
            .expectBody()
            .jsonPath("$.content").isEmpty()
            .jsonPath("$.totalElements").isEqualTo(0)
    }

    @Test
    fun findByAuthorIsni_invalidParameters_areABadRequest() {
        get("$CATALOG/author/$SEED_1?sort=authors")
            .expectStatus().isBadRequest
            .expectBody().jsonPath("$.errors[0].field").isEqualTo("sort")
        get("$CATALOG/author/$SEED_1?size=101")
            .expectStatus().isBadRequest
            .expectBody().jsonPath("$.errors[0].field").isEqualTo("size")
    }
}
