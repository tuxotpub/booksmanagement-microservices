package org.tuxotpub.booksmanager.author.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.tuxotpub.booksmanager.author.adapter.inbound.web.TestTokens.allEqualTo;
import static org.tuxotpub.booksmanager.author.adapter.inbound.web.TestTokens.atLeast;
import static org.tuxotpub.booksmanager.author.adapter.inbound.web.TestTokens.bearer;
import static org.tuxotpub.booksmanager.author.adapter.inbound.web.TestTokens.containsExactly;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;

/**
 * {@link AuthorCatalogController} on a running server (random port) with the full application:
 * security filter chain, correlation filter, exception handlers, Jackson settings, Flyway-migrated
 * H2 seeded by data.sql. Called over HTTP with {@link RestTestClient}. Read only: relies on the
 * seed authors 1–5 only, so authors created by other tests don't matter. Every request is anonymous
 * unless stated otherwise: the catalog is public.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import(TestTokens.Config.class)
@SuppressWarnings("checkstyle:AbbreviationAsWordInName") // *IT: selected by failsafe
class AuthorCatalogControllerTestIT {

  private static final String CATALOG = AuthorCatalogApi.PATH;

  /** ISNIs of the seed authors 1–5 (surname1…surname5, surname1@test.com…). */
  private static final String SEED_1 = "0000000121000016";

  private static final String SEED_2 = "0000000121000024";
  private static final String SEED_3 = "0000000121000032";
  private static final String SEED_4 = "0000000121000040";
  private static final String SEED_5 = "0000000121000059";

  /** JSON path of the ISNIs of the seed authors in a page (other tests add their own authors). */
  private static final String SEED_ISNIS =
      "$.content[?(@.email =~ /surname[1-5]@test\\.com/)].isni";

  @Autowired private RestTestClient client;

  @Test
  void findByIsni_returnsTheAuthorWithItsPublications() {
    client
        .get()
        .uri(CATALOG + "/{isni}", SEED_1)
        .exchange()
        .expectStatus()
        .isOk()
        .expectHeader()
        .contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
        .expectBody()
        .jsonPath("$.isni")
        .isEqualTo(SEED_1)
        .jsonPath("$.name")
        .isEqualTo("name1")
        .jsonPath("$.surname")
        .isEqualTo("surname1")
        .jsonPath("$.email")
        .isEqualTo("surname1@test.com")
        .jsonPath("$.id")
        .doesNotExist()
        .jsonPath("$.publications[*].isbn")
        .value(containsExactly("isbn1", "isbn3", "isbn4"))
        .jsonPath("$.publications[*].title")
        .value(containsExactly("title1", "title3", "title4"))
        .jsonPath("$.publications[0].description")
        .isEqualTo("desc1")
        .jsonPath("$.publications[0].releaseDate")
        .isEqualTo("01.07.2016")
        .jsonPath("$.publications[*].status")
        .value(allEqualTo("CONFIRMED"));
  }

  @Test
  void findByIsni_isPublicForSignedInUsersToo() {
    client
        .get()
        .uri(CATALOG + "/{isni}", SEED_2)
        .headers(bearer(TestTokens.READER))
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.isni")
        .isEqualTo(SEED_2);
  }

  @Test
  void findByIsni_unknown_isNotFoundProblem() {
    client
        .get()
        .uri(CATALOG + "/no-such-isni")
        .header("X-Request-Id", "catalog-it-1")
        .exchange()
        .expectStatus()
        .isNotFound()
        .expectHeader()
        .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        .expectHeader()
        .valueEquals("X-Request-Id", "catalog-it-1")
        .expectBody()
        .jsonPath("$.status")
        .isEqualTo(404)
        .jsonPath("$.detail")
        .isEqualTo("Author with ISNI no-such-isni not found")
        .jsonPath("$.instance")
        .isEqualTo(CATALOG + "/no-such-isni")
        .jsonPath("$.correlationId")
        .isEqualTo("catalog-it-1");
  }

  @Test
  void findByIsni_tooLong_isBadRequest() {
    client
        .get()
        .uri(CATALOG + "/" + "x".repeat(AuthorDto.MAX_LENGTH + 1))
        .exchange()
        .expectStatus()
        .isBadRequest()
        .expectHeader()
        .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
  }

  @Test
  void findByEmail_returnsTheAuthor() {
    client
        .get()
        .uri(CATALOG + "/email/{email}", "surname4@test.com")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.isni")
        .isEqualTo(SEED_4)
        .jsonPath("$.publications[*].isbn")
        .value(containsExactly("isbn2", "isbn5"));
  }

  @Test
  void findByEmail_unknown_isNotFoundProblem() {
    client
        .get()
        .uri(CATALOG + "/email/{email}", "nobody@test.com")
        .exchange()
        .expectStatus()
        .isNotFound()
        .expectBody()
        .jsonPath("$.detail")
        .isEqualTo("Author with email nobody@test.com not found");
  }

  @Test
  void findAll_withoutParameters_isTheFirstPageOrderedByIsni() {
    // the seed ISNIs are the lowest, so they come first
    client
        .get()
        .uri(CATALOG)
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.page")
        .isEqualTo(0)
        .jsonPath("$.size")
        .isEqualTo(20)
        .jsonPath("$.totalElements")
        .value(atLeast(5))
        .jsonPath("$.content[0:5].isni")
        .value(containsExactly(SEED_1, SEED_2, SEED_3, SEED_4, SEED_5))
        .jsonPath("$.content[*].id")
        .isEmpty();
  }

  @Test
  void findAll_returnsTheRequestedPage() {
    client
        .get()
        .uri(CATALOG + "?page=1&size=2")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.page")
        .isEqualTo(1)
        .jsonPath("$.size")
        .isEqualTo(2)
        .jsonPath("$.content[*].isni")
        .value(containsExactly(SEED_3, SEED_4))
        .jsonPath("$.totalPages")
        .value(atLeast(3));
  }

  @Test
  void findAll_isSorted() {
    client
        .get()
        .uri(CATALOG + "?sort=surname,desc&size=100")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath(SEED_ISNIS)
        .value(containsExactly(SEED_5, SEED_4, SEED_3, SEED_2, SEED_1));
    client
        .get()
        .uri(CATALOG + "?sort=email&size=100")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath(SEED_ISNIS)
        .value(containsExactly(SEED_1, SEED_2, SEED_3, SEED_4, SEED_5));
  }

  @Test
  void findAll_beyondTheLastPage_isEmpty() {
    client
        .get()
        .uri(CATALOG + "?page=1000000&size=100")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.content")
        .isEmpty();
  }

  @Test
  void findAll_unknownSort_isBadRequest() {
    client
        .get()
        .uri(CATALOG + "?sort=id")
        .exchange()
        .expectStatus()
        .isBadRequest()
        .expectHeader()
        .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        .expectBody()
        .jsonPath("$.errors[0].field")
        .isEqualTo("sort");
  }

  @Test
  void findAll_pageParametersOutOfRange_areBadRequest() {
    client
        .get()
        .uri(CATALOG + "?size=101")
        .exchange()
        .expectStatus()
        .isBadRequest()
        .expectBody()
        .jsonPath("$.errors[0].field")
        .isEqualTo("size");
    client
        .get()
        .uri(CATALOG + "?size=0")
        .exchange()
        .expectStatus()
        .isBadRequest()
        .expectBody()
        .jsonPath("$.errors[0].field")
        .isEqualTo("size");
    client
        .get()
        .uri(CATALOG + "?page=-1")
        .exchange()
        .expectStatus()
        .isBadRequest()
        .expectBody()
        .jsonPath("$.errors[0].field")
        .isEqualTo("page");
  }

  @Test
  void findAll_nonNumericPage_isBadRequestWithoutTheValue() {
    client
        .get()
        .uri(CATALOG + "?page=abc")
        .exchange()
        .expectStatus()
        .isBadRequest()
        .expectBody()
        .consumeWith(result ->
            assertThat(new String(result.getResponseBody(), StandardCharsets.UTF_8))
                .doesNotContain("abc"));
  }
}
