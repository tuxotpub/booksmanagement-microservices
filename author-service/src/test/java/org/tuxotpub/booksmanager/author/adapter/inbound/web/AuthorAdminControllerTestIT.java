package org.tuxotpub.booksmanager.author.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.verify;
import static org.tuxotpub.booksmanager.author.adapter.inbound.web.TestTokens.LIBRARIAN;
import static org.tuxotpub.booksmanager.author.adapter.inbound.web.TestTokens.READER;
import static org.tuxotpub.booksmanager.author.adapter.inbound.web.TestTokens.allEqualTo;
import static org.tuxotpub.booksmanager.author.adapter.inbound.web.TestTokens.bearer;
import static org.tuxotpub.booksmanager.author.adapter.inbound.web.TestTokens.containsExactly;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.OutboxEventEntity;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.OutboxJpaRepository;

/**
 * {@link AuthorAdminController} on a running server (random port) with the full application:
 * security filter chain, correlation filter, exception handlers, Jackson settings, Flyway-migrated
 * H2 seeded by data.sql. Called over HTTP with {@link RestTestClient}; the bearer tokens are
 * decoded by the test {@code JwtDecoder} of {@link TestTokens.Config} (no Keycloak needed).
 * Mutating tests use their own authors (ISNIs from {@link #isni}, emails {@code …@admin-it.test})
 * and delete them again, so the seed data stays intact. The outbox rows are deleted in the
 * transaction that writes them (Debezium reads the WAL), so they are captured on their way into
 * {@code bm.outbox}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import(TestTokens.Config.class)
@SuppressWarnings("checkstyle:AbbreviationAsWordInName") // *IT: selected by failsafe
class AuthorAdminControllerTestIT {

  private static final String ADMIN = AuthorAdminApi.PATH;
  private static final String CATALOG = AuthorCatalogApi.PATH;

  /** ISNI of the seed author 1. */
  private static final String SEED_1 = "0000000121000016";

  @Autowired private RestTestClient client;

  @Autowired private JdbcTemplate jdbc;

  /** Records the outbox rows written (deleted again at once: Debezium reads them from the WAL). */
  @MockitoSpyBean private OutboxJpaRepository outboxRepository;

  /** An ISNI used neither by the seed data nor by other test classes, one per {@code n}. */
  private static String isni(int n) {
    return String.format("%016d", 991_000_000_000L + n);
  }

  private static String author(String isni, String name, String email, String... isbns) {
    StringBuilder refs = new StringBuilder();
    for (String isbn : isbns) {
      refs.append(refs.isEmpty() ? "" : ",")
          .append(
              "{\"isbn\":\"%1$s\",\"title\":\"Title %1$s\",\"releaseDate\":\"02.01.2020\"}"
                  .formatted(isbn));
    }
    String json =
        """
        {"isni":"%s","name":"%s","surname":"admin-it","email":"%s","publications":[%s]}
        """;
    return json.formatted(isni, name, email, refs);
  }

  /**
   * Outbox payload of an {@code AuthorPublicationsChanged} of an author made by {@link #author}.
   */
  private static String payload(
      String isni, String name, String email, String added, String removed, String kept) {
    return ("{\"isni\":\"%s\",\"name\":\"%s\",\"surname\":\"admin-it\",\"email\":\"%s\""
            + ",\"addedIsbns\":%s,\"removedIsbns\":%s,\"keptIsbns\":%s}")
        .formatted(isni, name, email, added, removed, kept);
  }

  /**
   * Payloads of the {@code AuthorPublicationsChanged} rows written for the author {@code isni}, in
   * insertion order; checks that none of its rows is left in the table.
   */
  private List<String> outboxPayloads(String isni) {
    assertThat(
            jdbc.queryForObject(
                "select count(*) from bm.outbox where aggregateid = ?", Long.class, isni))
        .isZero();
    ArgumentCaptor<OutboxEventEntity> rows = ArgumentCaptor.forClass(OutboxEventEntity.class);
    verify(outboxRepository, atLeast(0)).saveAndFlush(rows.capture());
    return rows.getAllValues().stream()
        .filter(it ->
            isni.equals(it.getAggregateId()) && "AuthorPublicationsChanged".equals(it.getType()))
        .map(OutboxEventEntity::getPayload)
        .toList();
  }

  private ResponseSpec post(String token, String body) {
    return client
        .post()
        .uri(ADMIN)
        .headers(bearer(token))
        .contentType(MediaType.APPLICATION_JSON)
        .body(body)
        .exchange();
  }

  private ResponseSpec put(String token, String body) {
    return client
        .put()
        .uri(ADMIN)
        .headers(bearer(token))
        .contentType(MediaType.APPLICATION_JSON)
        .body(body)
        .exchange();
  }

  private ResponseSpec delete(String token, String isni) {
    return client.delete().uri(ADMIN + "/{isni}", isni).headers(bearer(token)).exchange();
  }

  private ResponseSpec getAuthor(String isni) {
    return client.get().uri(CATALOG + "/{isni}", isni).exchange();
  }

  /** The response body does not contain {@code text}. */
  private static void assertBodyLacks(ResponseSpec response, String... texts) {
    response
        .expectBody()
        .consumeWith(result ->
            assertThat(new String(result.getResponseBody(), StandardCharsets.UTF_8))
                .doesNotContain(texts));
  }

  // ----- save (POST) -----

  @Test
  void save_createsTheAuthorWithPendingReferences() {
    String isni = isni(1);
    post(LIBRARIAN, author(isni, "created", "save@admin-it.test", "isbn900", "isbn901"))
        .expectStatus()
        .isOk()
        .expectHeader()
        .contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
        .expectBody()
        .jsonPath("$.isni")
        .isEqualTo(isni)
        .jsonPath("$.name")
        .isEqualTo("created")
        .jsonPath("$.id")
        .doesNotExist()
        .jsonPath("$.publications[*].isbn")
        .value(containsExactly("isbn900", "isbn901"))
        .jsonPath("$.publications[*].title")
        .value(containsExactly("Title isbn900", "Title isbn901"))
        .jsonPath("$.publications[0].releaseDate")
        .isEqualTo("02.01.2020")
        .jsonPath("$.publications[*].status")
        .value(allEqualTo("PENDING"));

    getAuthor(isni)
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.email")
        .isEqualTo("save@admin-it.test");
    // the reference change went through the outbox
    assertThat(outboxPayloads(isni))
        .containsExactly(
            payload(
                isni, "created", "save@admin-it.test", "[\"isbn900\",\"isbn901\"]", "[]", "[]"));

    deleteAuthor(isni);
  }

  @Test
  void save_trimsText() {
    String isni = isni(2);
    post(
            LIBRARIAN,
            """
            {"isni":"  %s ","name":"  padded ","surname":"admin-it","email":" trim@admin-it.test ",
             "publications":[{"isbn":" isbn910 ","title":" Title 910 "},
                             {"isbn":"isbn911","title":"Title 911","status":"CONFIRMED"}]}
            """
                .formatted(isni))
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.isni")
        .isEqualTo(isni)
        .jsonPath("$.name")
        .isEqualTo("padded")
        .jsonPath("$.email")
        .isEqualTo("trim@admin-it.test")
        .jsonPath("$.publications[*].isbn")
        .value(containsExactly("isbn910", "isbn911"))
        .jsonPath("$.publications[*].title")
        .value(containsExactly("Title 910", "Title 911"))
        // a status sent by the client is ignored
        .jsonPath("$.publications[*].status")
        .value(allEqualTo("PENDING"));

    deleteAuthor(isni);
  }

  @Test
  void save_duplicateReferences_isBadRequest() {
    post(LIBRARIAN, author(isni(2), "dup", "dup-refs@admin-it.test", "isbn910", "isbn910"))
        .expectStatus()
        .isBadRequest()
        .expectHeader()
        .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        .expectBody()
        .jsonPath("$.errors[0].field")
        .isEqualTo("publications")
        .jsonPath("$.errors[0].message")
        .isEqualTo("must not contain the same ISBN twice");
  }

  @Test
  void save_existingIsni_isConflict() {
    post(LIBRARIAN, author(SEED_1, "dup", "dup@admin-it.test", "isbn1"))
        .expectStatus()
        .isEqualTo(409)
        .expectHeader()
        .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        .expectBody()
        .jsonPath("$.detail")
        .isEqualTo("An author with ISNI " + SEED_1 + " already exists.");
  }

  @Test
  void save_existingEmail_isConflictWithoutInternals() {
    ResponseSpec response =
        post(LIBRARIAN, author(isni(3), "dup", "surname1@test.com", "isbn1"))
            .expectStatus()
            .isEqualTo(409)
            .expectHeader()
            .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
    assertBodyLacks(response, "constraint", "SQL");
    getAuthor(isni(3)).expectStatus().isNotFound();
  }

  @Test
  void save_withoutIsni_isBadRequest() {
    post(
            LIBRARIAN,
            """
            {"name":"n","surname":"s","email":"noisni@admin-it.test","publications":[{"isbn":"isbn1","title":"Title isbn1"}]}
            """)
        .expectStatus()
        .isBadRequest()
        .expectHeader()
        .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        .expectBody()
        .jsonPath("$.errors[0].field")
        .isEqualTo("isni")
        .jsonPath("$.errors[0].message")
        .isEqualTo("must not be blank");
  }

  @Test
  void save_withoutPublications_createsTheAuthor() {
    String isni = isni(4);
    post(LIBRARIAN, author(isni, "n", "nopub@admin-it.test"))
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.publications.length()")
        .isEqualTo(0);
    getAuthor(isni).expectStatus().isOk();

    deleteAuthor(isni);
  }

  @Test
  void save_tooLongField_isBadRequestWithoutTheValue() {
    String longName = "x".repeat(AuthorDto.MAX_LENGTH + 1);
    ResponseSpec response =
        post(LIBRARIAN, author(isni(5), longName, "long@admin-it.test", "isbn1"))
            .expectStatus()
            .isBadRequest();
    response.expectBody().jsonPath("$.errors[0].field").isEqualTo("name");
    assertBodyLacks(response, longName);
  }

  @Test
  void save_unknownProperty_isBadRequestWithoutParserInternals() {
    ResponseSpec response =
        post(
                LIBRARIAN,
                """
                {"id":1,"isni":"%s","name":"n","surname":"s","email":"id@admin-it.test","publications":[{"isbn":"isbn1","title":"Title isbn1"}]}
                """
                    .formatted(isni(6)))
            .expectStatus()
            .isBadRequest();
    response.expectBody().jsonPath("$.detail").isEqualTo("Failed to read request");
    assertBodyLacks(response, "jackson");
  }

  @Test
  void save_withoutBody_isBadRequest() {
    client
        .post()
        .uri(ADMIN)
        .headers(bearer(LIBRARIAN))
        .contentType(MediaType.APPLICATION_JSON)
        .exchange()
        .expectStatus()
        .isBadRequest();
  }

  @Test
  void save_otherContentType_isUnsupported() {
    client
        .post()
        .uri(ADMIN)
        .headers(bearer(LIBRARIAN))
        .contentType(MediaType.TEXT_PLAIN)
        .body("x")
        .exchange()
        .expectStatus()
        .isEqualTo(415);
  }

  // ----- update (PUT) -----

  @Test
  void update_changesTheAuthorAndMergesTheReferences() {
    String isni = isni(10);
    post(LIBRARIAN, author(isni, "before", "update@admin-it.test", "isbn920", "isbn921"))
        .expectStatus()
        .isOk();

    // keep 921, drop 920, add 922
    put(LIBRARIAN, author(isni, "after", "update@admin-it.test", "isbn921", "isbn922"))
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.isni")
        .isEqualTo(isni)
        .jsonPath("$.name")
        .isEqualTo("after")
        .jsonPath("$.publications[*].isbn")
        .value(containsExactly("isbn921", "isbn922"));

    getAuthor(isni)
        .expectBody()
        .jsonPath("$.name")
        .isEqualTo("after")
        .jsonPath("$.publications[*].isbn")
        .value(containsExactly("isbn921", "isbn922"));
    assertThat(outboxPayloads(isni))
        .containsExactly(
            payload(
                isni, "before", "update@admin-it.test", "[\"isbn920\",\"isbn921\"]", "[]", "[]"),
            // the name changed: publication-service refreshes it on the kept reference 921 too
            payload(
                isni,
                "after",
                "update@admin-it.test",
                "[\"isbn922\"]",
                "[\"isbn920\"]",
                "[\"isbn921\"]"));

    deleteAuthor(isni);
  }

  @Test
  void update_unknownIsni_isNotFound() {
    put(LIBRARIAN, author(isni(11), "ghost", "ghost@admin-it.test", "isbn1"))
        .expectStatus()
        .isNotFound()
        .expectHeader()
        .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        .expectBody()
        .jsonPath("$.detail")
        .isEqualTo("Author with ISNI " + isni(11) + " not found");
  }

  @Test
  void update_invalidBody_isBadRequest() {
    put(
            LIBRARIAN,
            """
            {"isni":"%s","name":"","surname":"s","email":"e@admin-it.test","publications":[{"isbn":"isbn1","title":"Title isbn1"}]}
            """
                .formatted(SEED_1))
        .expectStatus()
        .isBadRequest()
        .expectBody()
        .jsonPath("$.errors[0].field")
        .isEqualTo("name");
    getAuthor(SEED_1).expectBody().jsonPath("$.name").isEqualTo("name1");
  }

  // ----- deleteByIsni (DELETE) -----

  @Test
  void deleteByIsni_removesTheAuthor() {
    String isni = isni(20);
    post(LIBRARIAN, author(isni, "doomed", "delete@admin-it.test", "isbn930"))
        .expectStatus()
        .isOk();

    delete(LIBRARIAN, isni).expectStatus().isOk().expectBody(String.class).isEqualTo("true");

    getAuthor(isni).expectStatus().isNotFound();
    assertThat(outboxPayloads(isni))
        .last()
        .isEqualTo(payload(isni, "doomed", "delete@admin-it.test", "[]", "[\"isbn930\"]", "[]"));
  }

  @Test
  void deleteByIsni_unknown_isNotFound() {
    client
        .delete()
        .uri(ADMIN + "/{isni}", isni(21))
        .headers(bearer(LIBRARIAN))
        .header("X-Request-Id", "admin-it-1")
        .exchange()
        .expectStatus()
        .isNotFound()
        .expectHeader()
        .valueEquals("X-Request-Id", "admin-it-1")
        .expectBody()
        .jsonPath("$.correlationId")
        .isEqualTo("admin-it-1")
        .jsonPath("$.instance")
        .isEqualTo(ADMIN + "/" + isni(21));
  }

  // ----- security -----

  @Test
  void anonymousRequests_areUnauthorized() {
    client
        .post()
        .uri(ADMIN)
        .contentType(MediaType.APPLICATION_JSON)
        .body(author(isni(30), "anon", "anon@admin-it.test", "isbn1"))
        .exchange()
        .expectStatus()
        .isUnauthorized()
        .expectHeader()
        .value(HttpHeaders.WWW_AUTHENTICATE, value -> assertThat(value).startsWith("Bearer"))
        .expectHeader()
        .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
    client
        .put()
        .uri(ADMIN)
        .contentType(MediaType.APPLICATION_JSON)
        .body(author(SEED_1, "hacked", "x@admin-it.test", "isbn1"))
        .exchange()
        .expectStatus()
        .isUnauthorized();
    client.delete().uri(ADMIN + "/{isni}", SEED_1).exchange().expectStatus().isUnauthorized();

    getAuthor(isni(30)).expectStatus().isNotFound();
    getAuthor(SEED_1).expectBody().jsonPath("$.name").isEqualTo("name1");
  }

  @Test
  void signedInUsersWithoutTheLibrarianRole_areForbidden() {
    post(READER, author(isni(31), "reader", "reader@admin-it.test", "isbn1"))
        .expectStatus()
        .isForbidden()
        .expectHeader()
        .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
    put(READER, author(SEED_1, "hacked", "x@admin-it.test", "isbn1")).expectStatus().isForbidden();
    delete(READER, SEED_1).expectStatus().isForbidden();

    getAuthor(isni(31)).expectStatus().isNotFound();
    getAuthor(SEED_1).expectBody().jsonPath("$.name").isEqualTo("name1");
  }

  @Test
  void anInvalidToken_isUnauthorized() {
    delete("not-a-jwt", SEED_1)
        .expectStatus()
        .isUnauthorized()
        .expectHeader()
        .value(HttpHeaders.WWW_AUTHENTICATE, value -> assertThat(value).contains("invalid_token"));
  }

  private void deleteAuthor(String isni) {
    delete(LIBRARIAN, isni).expectStatus().isOk();
  }
}
