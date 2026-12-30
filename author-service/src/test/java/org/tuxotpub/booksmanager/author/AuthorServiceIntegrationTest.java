package org.tuxotpub.booksmanager.author;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.tuxotpub.booksmanager.author.domain.TestPublications.isbns;
import static org.tuxotpub.booksmanager.author.domain.TestPublications.publication;

import jakarta.validation.ConstraintViolationException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.errors.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.tuxotpub.booksmanager.author.adapter.inbound.messaging.EventRecords;
import org.tuxotpub.booksmanager.author.adapter.inbound.messaging.PublicationEventListener;
import org.tuxotpub.booksmanager.author.adapter.inbound.messaging.PublicationReplyListener;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.OutboxEventEntity;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.OutboxJpaRepository;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.OutboxRelay;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.ReplyOutboxEventEntity;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.ReplyOutboxJpaRepository;
import org.tuxotpub.booksmanager.author.adapter.outbound.persistence.AuthorEntity;
import org.tuxotpub.booksmanager.author.adapter.outbound.persistence.AuthorJpaRepository;
import org.tuxotpub.booksmanager.author.application.port.inbound.PublicationSyncUseCase;
import org.tuxotpub.booksmanager.author.domain.Isni;
import org.tuxotpub.booksmanager.common.logging.CorrelationIdFilter;

/**
 * Full stack against the author-service's own (H2) database, migrated by Flyway (db/migration) and
 * seeded by data.sql. Mutating tests use their own authors (ISNIs from {@link #isni}) and
 * publication ISBNs "isbn1xx" so the seed data stays intact. Requests carry a mock access token
 * ({@code jwt()}, no Keycloak needed). There is no Kafka: publication-service's events and replies
 * are handed to the listener directly, the outbox relay sends this service's replies to the mocked
 * {@link KafkaTemplate} and doesn't run on its own ({@link #relay} runs it). Debezium's side of the
 * outbox ({@code bm.outbox}) is checked through the rows written.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AuthorServiceIntegrationTest {

  /** ISNI of the seeded author 1. */
  private static final String SEED_1 = "0000000121000016";

  private static final String SEED_4 = "0000000121000040";

  private static final String ADMIN = "/api/admin/authors";

  @Autowired private MockMvc mockMvc;

  @Autowired private JdbcTemplate jdbc;

  /** Records the outbox rows written (deleted again at once: Debezium reads them from the WAL). */
  @MockitoSpyBean private OutboxJpaRepository outboxRepository;

  /** Records the saga reply rows written (the relay deletes them once Kafka acknowledged them). */
  @MockitoSpyBean private ReplyOutboxJpaRepository replyOutboxRepository;

  @Autowired private PublicationEventListener publicationEventListener;

  @Autowired private PublicationReplyListener publicationReplyListener;

  @Autowired private OutboxRelay outboxRelay;

  @Autowired private PublicationSyncUseCase publicationSync;

  @Autowired private AuthorJpaRepository authorJpaRepository;

  @MockitoBean private KafkaTemplate<String, String> kafka;

  private final JwtRequestPostProcessor librarian =
      jwt().authorities(new SimpleGrantedAuthority("ROLE_LIBRARIAN"));

  /** An ISNI not used by the seed data, one per {@code n}. */
  private static String isni(int n) {
    return String.format("%016d", 990_000_000_000L + n);
  }

  @BeforeEach
  @SuppressWarnings("unchecked")
  void kafkaAcknowledgesEverySend() {
    reset(kafka);
    when(kafka.send(any(ProducerRecord.class))).thenReturn(acknowledged());
  }

  private static CompletableFuture<SendResult<String, String>> acknowledged() {
    return CompletableFuture.completedFuture(null);
  }

  @Test
  void hibernateValidatesEntitiesBeforeWriting() {
    AuthorEntity entity = new AuthorEntity();
    entity.setIsni("entity-validation");
    entity.setName("n");
    entity.setSurname("x".repeat(256));
    entity.setEmail("entity-validation@x");

    ConstraintViolationException e =
        assertThrows(
            ConstraintViolationException.class, () -> authorJpaRepository.saveAndFlush(entity));

    assertThat(e.getConstraintViolations())
        .extracting(it -> it.getPropertyPath().toString())
        .containsExactly("surname");
  }

  @Test
  void seededAuthorHasItsPublications() throws Exception {
    mockMvc
        .perform(get("/api/authors/" + SEED_1))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.isni", equalTo(SEED_1)))
        .andExpect(jsonPath("$.id").doesNotExist())
        .andExpect(jsonPath("$.email", equalTo("surname1@test.com")))
        .andExpect(jsonPath("$.publications[*].isbn", contains("isbn1", "isbn3", "isbn4")))
        .andExpect(jsonPath("$.publications[*].status", everyItem(equalTo("CONFIRMED"))));
  }

  @Test
  void findAllLoadsPublications() throws Exception {
    mockMvc
        .perform(get("/api/authors"))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath(
                "$.content[?(@.isni == '" + SEED_4 + "')].publications[*].isbn",
                containsInAnyOrder("isbn2", "isbn5")))
        .andExpect(jsonPath("$.content[*].id").isEmpty());
  }

  @Test
  void listsArePagedByIsni() throws Exception {
    // seed ISNIs are the lowest, so authors of other tests come after them
    mockMvc
        .perform(get("/api/authors?page=1&size=2"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].isni", contains("0000000121000032", SEED_4)))
        .andExpect(
            jsonPath("$.content[1].publications[*].isbn", containsInAnyOrder("isbn2", "isbn5")))
        .andExpect(jsonPath("$.totalElements", greaterThanOrEqualTo(5)));
  }

  @Test
  void listsAreSorted() throws Exception {
    // only the seed authors (filtered by email) are known, other tests add theirs
    String seedIsnis = "$.content[?(@.email =~ /surname[1-5]@test\\.com/)].isni";
    mockMvc
        .perform(get("/api/authors?sort=surname,desc&size=100"))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath(
                seedIsnis,
                contains(
                    "0000000121000059",
                    SEED_4,
                    "0000000121000032",
                    "0000000121000024",
                    "0000000121000016")));
    mockMvc
        .perform(get("/api/authors?sort=email&size=100"))
        .andExpect(
            jsonPath(
                seedIsnis,
                contains(
                    "0000000121000016",
                    "0000000121000024",
                    "0000000121000032",
                    SEED_4,
                    "0000000121000059")));
  }

  @Test
  void unknownSortIsBadRequest() throws Exception {
    mockMvc
        .perform(get("/api/authors?sort=id"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field", equalTo("sort")));
  }

  @Test
  void pageBeyondTheEndIsEmpty() throws Exception {
    mockMvc
        .perform(get("/api/authors?page=1000000&size=100"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", hasSize(0)))
        .andExpect(jsonPath("$.totalElements", greaterThanOrEqualTo(5)));
  }

  @Test
  void pageOutOfRangeIsBadRequest() throws Exception {
    mockMvc
        .perform(get("/api/authors?size=101"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field", equalTo("size")));
  }

  @Test
  void createUpdateDelete() throws Exception {
    String isni = isni(1);
    mockMvc
        .perform(
            post(ADMIN)
                .with(librarian)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"isni":"%s","name":"new","surname":"author","email":"crud@test.com",
                     "publications":[{"isbn":"isbn100","title":"T100"},{"isbn":"isbn101","title":"T101"}]}
                    """
                        .formatted(isni)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.isni", equalTo(isni)))
        .andExpect(jsonPath("$.publications[*].isbn", containsInAnyOrder("isbn100", "isbn101")))
        .andExpect(jsonPath("$.publications[*].title", containsInAnyOrder("T100", "T101")))
        .andExpect(
            jsonPath("$.publications[*].status", everyItem(equalTo("PENDING")))); // until confirmed
    long id = idOf(isni);
    assertThat(rows("select count(*) from bm.author_publication where author_id = ?", id))
        .isEqualTo(2L);

    // keep 101, drop 100, add 102
    mockMvc
        .perform(
            put(ADMIN)
                .with(librarian)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"isni":"%s","name":"renamed","surname":"author","email":"crud@test.com",
                     "publications":[{"isbn":"isbn101","title":"ignored: kept"},{"isbn":"isbn102","title":"T102"}]}
                    """
                        .formatted(isni)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name", equalTo("renamed")))
        .andExpect(jsonPath("$.publications[*].isbn", containsInAnyOrder("isbn101", "isbn102")));
    mockMvc
        .perform(get("/api/authors/email/crud@test.com"))
        .andExpect(jsonPath("$.publications[*].isbn", contains("isbn101", "isbn102")))
        .andExpect(
            jsonPath(
                "$.publications[*].title",
                contains("T101", "T102"))); // the stored copy of 101 stays

    // audited (envers)
    assertThat(rows("select count(*) from bm_aud.author_aud where id = ? and isni = ?", id, isni))
        .isEqualTo(2L);
    assertThat(
            rows(
                "select count(*) from bm_aud.author_publication_aud where revtype = 0 and author_id"
                    + " = ?",
                id))
        .isEqualTo(3L); // 100, 101, 102 added
    assertThat(
            rows(
                "select count(*) from bm_aud.author_publication_aud where revtype = 2 and id in "
                    + "(select id from bm_aud.author_publication_aud where author_id = ?)",
                id))
        .isEqualTo(1L); // 100 removed

    mockMvc.perform(delete(ADMIN + "/" + isni).with(librarian)).andExpect(status().isOk());
    mockMvc.perform(get("/api/authors/" + isni)).andExpect(status().isNotFound());
    assertThat(rows("select count(*) from bm.author_publication where author_id = ?", id)).isZero();

    // outbox: one event per change of the publication references (or of the details), in commit
    // order, keyed by the ISNI
    String details = "\"surname\":\"author\",\"email\":\"crud@test.com\"";
    assertThat(outboxPayloads(isni))
        .containsExactly(
            "{\"isni\":\"%s\",\"name\":\"new\",%s,\"addedIsbns\":[\"isbn100\",\"isbn101\"],\"removedIsbns\":[],\"keptIsbns\":[]}"
                .formatted(isni, details),
            // renamed: the kept reference 101 gets the new name too
            "{\"isni\":\"%s\",\"name\":\"renamed\",%s,\"addedIsbns\":[\"isbn102\"],\"removedIsbns\":[\"isbn100\"],\"keptIsbns\":[\"isbn101\"]}"
                .formatted(isni, details),
            "{\"isni\":\"%s\",\"name\":\"renamed\",%s,\"addedIsbns\":[],\"removedIsbns\":[\"isbn101\",\"isbn102\"],\"keptIsbns\":[]}"
                .formatted(isni, details));
    assertThat(outboxRows(isni))
        .allMatch(it ->
            it.getAggregateType().equals("author")
                && it.getType().equals("AuthorPublicationsChanged"));
    assertThat(outboxRows(Long.toString(id))).isEmpty(); // the database id never leaves the service
    // deleted in the inserting transaction: Debezium publishes them from the WAL
    assertThat(rows("select count(*) from bm.outbox where aggregateid = ?", isni)).isZero();
    assertThat(replyRows(isni)).isEmpty(); // changes never go to the reply outbox
  }

  @Test
  void auditTimestampsAreSetOnCreateAndUpdate() throws Exception {
    LocalDateTime start = LocalDateTime.now().minusSeconds(1);
    String isni = createAuthor(isni(12), "timestamps@test.com");
    assertThat(timestamp("created_on", isni)).isAfter(start);
    assertThat(timestamp("updated_on", isni)).isAfter(start);

    LocalDateTime old = LocalDateTime.of(2000, 1, 1, 0, 0);
    jdbc.update("update bm.author set created_on = ?, updated_on = ? where isni = ?", old, old, isni);
    mockMvc
        .perform(
            put(ADMIN)
                .with(librarian)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"isni\":\"%s\",\"name\":\"renamed\",\"surname\":\"s\",\"email\":\"timestamps@test.com\"}"
                        .formatted(isni)))
        .andExpect(status().isOk());
    assertThat(timestamp("created_on", isni)).isEqualTo(old);
    assertThat(timestamp("updated_on", isni)).isAfter(start);
  }

  @Test
  void updateWithoutReferenceOrDetailChangeWritesNoOutboxEvent() throws Exception {
    String isni = createAuthor(isni(2), "noevent@test.com", "isbn130");
    String body =
        "{\"isni\":\"%s\",\"name\":\"%s\",\"surname\":\"s\",\"email\":\"noevent@test.com\",\"publications\":[{\"isbn\":\"isbn130\",\"title\":\"T\"}]}";
    mockMvc
        .perform(
            put(ADMIN)
                .with(librarian)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body.formatted(isni, "n")))
        .andExpect(status().isOk());
    assertThat(outboxPayloads(isni)).hasSize(1); // only the create

    // a changed detail is published for the kept references
    mockMvc
        .perform(
            put(ADMIN)
                .with(librarian)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body.formatted(isni, "renamed")))
        .andExpect(status().isOk());
    assertThat(outboxPayloads(isni))
        .last()
        .isEqualTo(
            "{\"isni\":\"%s\",\"name\":\"renamed\",\"surname\":\"s\",\"email\":\"noevent@test.com\",\"addedIsbns\":[],\"removedIsbns\":[],\"keptIsbns\":[\"isbn130\"]}"
                .formatted(isni));
  }

  @Test
  void publicationEventsUpdateTheAuthorsWithoutEcho() throws Exception {
    String isni = createAuthor(isni(3), "sync@test.com", "isbn120");
    String unknown = isni(99);

    // publication isbn121 now lists this author (and an unknown one), publication isbn120 no longer
    // does
    publicationEvent(
        "{\"isbn\":\"isbn121\",\"title\":\"Title 121\",\"releaseDate\":\"2020-01-02\",\"addedIsnis\":[\"%s\",\"%s\"],\"removedIsnis\":[]}"
            .formatted(isni, unknown));
    publicationEvent(
        "{\"isbn\":\"isbn120\",\"addedIsnis\":[],\"removedIsnis\":[\"%s\"]}".formatted(isni));
    publicationEvent(
        "{\"isbn\":\"isbn121\",\"title\":\"Title 121\",\"releaseDate\":\"2020-01-02\",\"addedIsnis\":[\"%s\"],\"removedIsnis\":[]}"
            .formatted(isni)); // redelivery

    mockMvc
        .perform(get("/api/authors/" + isni))
        .andExpect(jsonPath("$.publications[*].isbn", contains("isbn121")))
        .andExpect(jsonPath("$.publications[0].title", equalTo("Title 121")))
        .andExpect(jsonPath("$.publications[0].releaseDate", equalTo("02.01.2020")))
        .andExpect(
            jsonPath(
                "$.publications[*].status",
                contains("CONFIRMED"))); // linked by the other side: confirmed
    assertThat(outboxPayloads(isni))
        .hasSize(1); // only the create: synced changes are not published back

    // saga replies for isbn121 (keyed by it): confirm this author, reject the unknown one;
    // redelivery confirms again
    String confirmed =
        "{\"isbn\":\"isbn121\",\"confirmedIsnis\":[\"%1$s\"],\"authors\":[{\"isni\":\"%1$s\",\"name\":\"n\",\"surname\":\"s\",\"email\":\"sync@test.com\"}]}"
            .formatted(isni);
    assertThat(replyRows("isbn121"))
        .extracting(ReplyOutboxEventEntity::getType, ReplyOutboxEventEntity::getPayload)
        .containsExactly(
            tuple("PublicationAuthorsConfirmed", confirmed),
            tuple(
                "PublicationAuthorsRejected",
                "{\"isbn\":\"isbn121\",\"rejectedIsnis\":[\"%s\"]}".formatted(unknown)),
            tuple("PublicationAuthorsConfirmed", confirmed));

    // publication isbn121 was renamed: the author's copy follows
    publicationEvent(
        "{\"isbn\":\"isbn121\",\"title\":\"Renamed 121\",\"keptIsnis\":[\"%s\"]}".formatted(isni));
    mockMvc
        .perform(get("/api/authors/" + isni))
        .andExpect(jsonPath("$.publications[0].title", equalTo("Renamed 121")))
        .andExpect(jsonPath("$.publications[0].releaseDate").doesNotExist());
  }

  @Test
  void publicationServiceRepliesAreApplied() throws Exception {
    String isni =
        createAuthor(isni(4), "saga@test.com", "isbn140", "unknown-isbn141", "unknown-isbn142");
    assertThat(outboxRows(isni)).hasSize(1);

    // publication-service linked 140 (confirmed, with its details) and doesn't know 141 and 142:
    // the compensation marks them as rejected; redeliveries change nothing
    String confirmed =
        "{\"isni\":\"%s\",\"confirmedIsbns\":[\"isbn140\"],\"publications\":[{\"isbn\":\"isbn140\",\"title\":\"Confirmed isbn140\"}]}"
            .formatted(isni);
    String rejected =
        "{\"isni\":\"%s\",\"rejectedIsbns\":[\"unknown-isbn141\",\"unknown-isbn142\"]}"
            .formatted(isni);
    publicationReply("AuthorPublicationsConfirmed", isni, confirmed);
    publicationReply("AuthorPublicationsRejected", isni, rejected);
    publicationReply("AuthorPublicationsConfirmed", isni, confirmed);
    publicationReply("AuthorPublicationsRejected", isni, rejected);

    mockMvc
        .perform(get("/api/authors/" + isni))
        .andExpect(
            jsonPath(
                "$.publications[*].isbn",
                contains("isbn140", "unknown-isbn141", "unknown-isbn142")))
        // publication-service's details of the confirmed one, the client's of the others
        .andExpect(jsonPath("$.publications[*].title", contains("Confirmed isbn140", "T", "T")))
        .andExpect(
            jsonPath(
                "$.publications[*].status", contains("CONFIRMED", "REJECTED", "REJECTED")));
    assertThat(outboxPayloads(isni)).hasSize(1); // only the create: the reply publishes nothing
    assertThat(replyRows(isni)).isEmpty(); // and isn't answered
    assertThat(
            rows(
                "select count(*) from bm_aud.author_publication_aud where revtype = 1 and status ="
                    + " 'REJECTED' and author_id = ?",
                idOf(isni)))
        .isEqualTo(2L); // the status changes are audited
  }

  @Test
  @SuppressWarnings("unchecked")
  void theRelaySendsTheSagaRepliesToKafka() throws Exception {
    String isni = createAuthor(isni(9), "replies@test.com", "isbn161");
    publicationEvent(
        "{\"isbn\":\"isbn160\",\"title\":\"T160\",\"addedIsnis\":[\"%s\",\"%s\"],\"removedIsnis\":[]}"
            .formatted(isni, isni(97)));
    List<ReplyOutboxEventEntity> replies = replyRows("isbn160");
    assertThat(replies)
        .extracting(ReplyOutboxEventEntity::getType)
        .containsExactly("PublicationAuthorsConfirmed", "PublicationAuthorsRejected");

    relay();

    ArgumentCaptor<ProducerRecord<String, String>> sent =
        ArgumentCaptor.forClass(ProducerRecord.class);
    verify(kafka, atLeast(2)).send(sent.capture());
    List<ProducerRecord<String, String>> forIsbn160 =
        sent.getAllValues().stream().filter(it -> "isbn160".equals(it.key())).toList();
    assertThat(forIsbn160).extracting(ProducerRecord::topic).containsOnly("author.replies");
    assertThat(forIsbn160)
        .extracting(ProducerRecord::value)
        .containsExactly(replies.get(0).getPayload(), replies.get(1).getPayload());
    assertThat(forIsbn160)
        .extracting(
            it -> new String(it.headers().lastHeader("eventType").value(), StandardCharsets.UTF_8))
        .containsExactly("PublicationAuthorsConfirmed", "PublicationAuthorsRejected");
    assertThat(rows("select count(*) from bm.reply_outbox where aggregateid = 'isbn160'")).isZero();
  }

  @Test
  @SuppressWarnings("unchecked")
  void anUnacknowledgedReplyStaysUntilTheNextRun() throws Exception {
    String isni = createAuthor(isni(10), "outage@test.com", "isbn170");
    publicationEvent(
        "{\"isbn\":\"isbn171\",\"title\":\"T171\",\"addedIsnis\":[\"%s\"],\"removedIsnis\":[]}"
            .formatted(isni));
    when(kafka.send(any(ProducerRecord.class)))
        .thenReturn(CompletableFuture.failedFuture(new TimeoutException("down")));

    relay(); // Kafka down: kept, in order

    assertThat(rows("select count(*) from bm.reply_outbox where aggregateid = 'isbn171'"))
        .isEqualTo(1L);

    kafkaAcknowledgesEverySend(); // back again
    relay();

    assertThat(rows("select count(*) from bm.reply_outbox where aggregateid = 'isbn171'")).isZero();
  }

  @Test
  void idIsNotPartOfTheApi() throws Exception {
    mockMvc
        .perform(
            post(ADMIN)
                .with(librarian)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"id\":1,\"isni\":\"%s\",\"name\":\"n\",\"surname\":\"s\",\"email\":\"dup@test.com\"}"
                        .formatted(isni(5))))
        .andExpect(status().isBadRequest()); // unknown property
  }

  @Test
  void isniIsRequiredAndUnique() throws Exception {
    mockMvc
        .perform(
            post(ADMIN)
                .with(librarian)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"name\":\"n\",\"surname\":\"s\",\"email\":\"noisni@test.com\",\"publications\":[{\"isbn\":\"isbn1\",\"title\":\"T\"}]}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.detail", equalTo("isni: must not be blank")));
    mockMvc
        .perform(
            post(ADMIN)
                .with(librarian)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"isni\":\" %s \",\"name\":\"n\",\"surname\":\"s\",\"email\":\"dupisni@test.com\",\"publications\":[{\"isbn\":\"isbn1\",\"title\":\"T\"}]}"
                        .formatted(SEED_1)))
        .andExpect(status().isConflict())
        .andExpect(
            jsonPath("$.detail", equalTo("An author with ISNI " + SEED_1 + " already exists.")));
  }

  @Test
  void updateOfAnUnknownIsniIsNotFound() throws Exception {
    mockMvc
        .perform(
            put(ADMIN)
                .with(librarian)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"isni\":\"%s\",\"name\":\"ghost\",\"surname\":\"s\",\"email\":\"ghost@test.com\",\"publications\":[{\"isbn\":\"isbn1\",\"title\":\"T\"}]}"
                        .formatted(isni(6))))
        .andExpect(status().isNotFound());
  }

  @Test
  void anAuthorWithoutPublicationsIsAccepted() throws Exception {
    mockMvc
        .perform(
            post(ADMIN)
                .with(librarian)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"isni\":\"%s\",\"name\":\"n\",\"surname\":\"s\",\"email\":\"nobooks@test.com\",\"publications\":[]}"
                        .formatted(isni(11))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.publications", hasSize(0)));
    mockMvc.perform(delete(ADMIN + "/" + isni(11)).with(librarian)).andExpect(status().isOk());
  }

  @Test
  void duplicateIsbnsAreRejected() throws Exception {
    mockMvc
        .perform(
            post(ADMIN)
                .with(librarian)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"isni\":\"%s\",\"name\":\"n\",\"surname\":\"s\",\"email\":\"dups@test.com\",\"publications\":[{\"isbn\":\"isbn110\",\"title\":\"T\"},{\"isbn\":\"isbn110\",\"title\":\"T\"}]}"
                        .formatted(isni(7))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("publications"));
  }

  @Test
  void schemaIsMigratedByFlyway() {
    assertThat(
            jdbc.queryForList(
                "select version from bm.flyway_schema_history where type = 'SQL' and success order"
                    + " by installed_rank",
                String.class))
        .containsExactly("1");
  }

  @Test
  void openApiDocs() throws Exception {
    mockMvc
        .perform(get("/v3/api-docs/catalog"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.paths['/api/authors/{isni}']").exists())
        .andExpect(jsonPath("$.paths['/api/authors/publication/{isbn}']").doesNotExist())
        .andExpect(jsonPath("$.paths['/api/admin/authors']").doesNotExist())
        .andExpect(jsonPath("$.components.schemas.AuthorDto.properties.id").doesNotExist())
        .andExpect(jsonPath("$.info.version").isNotEmpty())
        .andExpect(jsonPath("$.paths['/api/authors/{isni}'].get.security").doesNotExist())
        .andExpect(jsonPath("$.paths['/api/authors/{isni}'].get.responses['401']").doesNotExist())
        .andExpect(jsonPath("$.paths['/api/authors/me']").doesNotExist())
        .andExpect(jsonPath("$.paths['/api/authors/email/{email}'].get.security").doesNotExist())
        .andExpect(
            jsonPath("$.paths['/api/authors/email/{email}'].get.responses['401']").doesNotExist());
    mockMvc
        .perform(get("/v3/api-docs/admin").with(librarian))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.paths['/api/authors/{isni}']").doesNotExist())
        .andExpect(jsonPath("$.components.securitySchemes.bearer-jwt.scheme").value("bearer"))
        .andExpect(jsonPath("$.paths['/api/admin/authors'].put.security[0].bearer-jwt").exists())
        .andExpect(
            jsonPath(
                    "$.paths['/api/admin/authors'].put.responses['401'].content['application/problem+json']")
                .exists())
        .andExpect(jsonPath("$.paths['/api/admin/authors'].put.responses['400']").exists())
        .andExpect(
            jsonPath("$.paths['/api/admin/authors/{isni}'].delete.security[0].bearer-jwt")
                .exists());
  }

  @Test
  void onlyLibrariansGetTheAdminApiDocs() throws Exception {
    mockMvc.perform(get("/v3/api-docs/swagger-config")).andExpect(status().isOk());
    mockMvc.perform(get("/v3/api-docs/admin")).andExpect(status().isUnauthorized());
    mockMvc.perform(get("/v3/api-docs.yaml/admin")).andExpect(status().isUnauthorized());
    mockMvc.perform(get("/v3/api-docs")).andExpect(status().isUnauthorized());
    mockMvc.perform(get("/v3/api-docs/admin").with(jwt())).andExpect(status().isForbidden());
  }

  @Test
  void confirmedReferencesAreNoLongerPending() throws Exception {
    String isni = createAuthor(isni(8), "confirm@test.com", "isbn150", "isbn151");
    mockMvc
        .perform(get("/api/authors/" + isni))
        .andExpect(jsonPath("$.publications[*].status", contains("PENDING", "PENDING")));

    // the other service linked 150 (its Kafka reply); a stale rejection of the confirmed 150
    // changes nothing
    publicationSync.onAuthorPublicationsConfirmed(
        new Isni(isni), Set.of(publication("isbn150", "Confirmed")));
    publicationSync.onAuthorPublicationsConfirmed(
        new Isni(isni), Set.of(publication("isbn150", "Confirmed"))); // redelivery
    publicationSync.onAuthorPublicationsRejected(new Isni(isni), isbns("isbn150"));

    mockMvc
        .perform(get("/api/authors/" + isni))
        .andExpect(jsonPath("$.publications[*].isbn", contains("isbn150", "isbn151")))
        .andExpect(jsonPath("$.publications[*].status", contains("CONFIRMED", "PENDING")));
    assertThat(outboxPayloads(isni)).hasSize(1); // only the create: replies are not answered
    assertThat(
            rows(
                "select count(*) from bm_aud.author_publication_aud where revtype = 1 and status ="
                    + " 'CONFIRMED' and author_id = ?",
                idOf(isni)))
        .isEqualTo(1L); // the status change is audited
  }

  @Test
  void anonymousUsersCanReadButNotChange() throws Exception {
    mockMvc.perform(get("/api/authors/" + SEED_1)).andExpect(status().isOk());
    mockMvc.perform(get("/api/authors/email/surname1@test.com")).andExpect(status().isOk());
    mockMvc
        .perform(
            post(ADMIN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"anon@test.com\"}")
                .header("X-Request-Id", "anon-1"))
        .andExpect(status().isUnauthorized())
        .andExpect(header().string("WWW-Authenticate", "Bearer"))
        .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.correlationId", equalTo("anon-1")))
        .andExpect(jsonPath("$.instance", equalTo(ADMIN)));
    mockMvc.perform(delete(ADMIN + "/" + SEED_1)).andExpect(status().isUnauthorized());
  }

  @Test
  void signedInUsersWithoutTheLibrarianRoleCanOnlyRead() throws Exception {
    JwtRequestPostProcessor user =
        jwt().jwt(it -> it.subject("someone")); // a valid token, but no realm role
    mockMvc.perform(get("/api/authors/" + SEED_1).with(user)).andExpect(status().isOk());
    mockMvc
        .perform(
            put(ADMIN)
                .with(user)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"isni\":\"%s\",\"name\":\"hacked\",\"surname\":\"surname1\",\"email\":\"surname1@test.com\"}"
                        .formatted(SEED_1)))
        .andExpect(status().isForbidden())
        .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
    mockMvc
        .perform(post(ADMIN).with(user).contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isForbidden());
    mockMvc.perform(delete(ADMIN + "/" + SEED_1).with(user)).andExpect(status().isForbidden());
    mockMvc
        .perform(get("/api/authors/email/surname1@test.com").with(user))
        .andExpect(status().isOk());
    mockMvc.perform(get("/api/authors/" + SEED_1)).andExpect(jsonPath("$.name", equalTo("name1")));
  }

  @Test
  void unknownProperty_is400WithoutParserInternals() throws Exception {
    mockMvc
        .perform(
            post(ADMIN)
                .with(librarian)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"x\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.detail", equalTo("Failed to read request")))
        .andExpect(content().string(not(containsString("jackson"))))
        .andExpect(content().string(not(containsString("password"))));
  }

  @Test
  void errorResponseIsProblemWithTheCorrelationId() throws Exception {
    mockMvc
        .perform(get("/api/authors/" + isni(98)).header("X-Request-Id", "it-123"))
        .andExpect(status().isNotFound())
        .andExpect(header().string("X-Request-Id", "it-123"))
        .andExpect(jsonPath("$.correlationId", equalTo("it-123")))
        .andExpect(jsonPath("$.instance", equalTo("/api/authors/" + isni(98))));
  }

  /** Creates an author through the API; returns its ISNI. */
  private String createAuthor(String isni, String email, String... isbns) throws Exception {
    String refs =
        Arrays.stream(isbns)
            .map(it -> "{\"isbn\":\"" + it + "\",\"title\":\"T\"}")
            .collect(Collectors.joining(", "));
    mockMvc
        .perform(
            post(ADMIN)
                .with(librarian)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"isni\":\"%s\",\"name\":\"n\",\"surname\":\"s\",\"email\":\"%s\",\"publications\":[%s]}"
                        .formatted(isni, email, refs)))
        .andExpect(status().isOk());
    return isni;
  }

  /** Database id of the author {@code isni} (internal, for SQL checks only). */
  private LocalDateTime timestamp(String column, String isni) {
    return jdbc.queryForObject(
        "select " + column + " from bm.author where isni = ?", LocalDateTime.class, isni);
  }

  private long idOf(String isni) {
    return jdbc.queryForObject("select id from bm.author where isni = ?", Long.class, isni);
  }

  private void publicationEvent(String json) {
    publicationEvent("PublicationAuthorsChanged", json);
  }

  private void publicationEvent(String eventType, String json) {
    ConsumerRecord<String, String> record =
        new ConsumerRecord<>(PublicationEventListener.EVENTS_TOPIC, 0, 0L, null, json);
    record
        .headers()
        .add(EventRecords.EVENT_TYPE_HEADER, eventType.getBytes(StandardCharsets.UTF_8));
    publicationEventListener.onMessage(record);
  }

  /** A saga reply of publication-service (topic publication.replies, key = the author's ISNI). */
  private void publicationReply(String eventType, String isni, String json) {
    ConsumerRecord<String, String> record =
        new ConsumerRecord<>(PublicationReplyListener.REPLIES_TOPIC, 0, 0L, isni, json);
    record
        .headers()
        .add(EventRecords.EVENT_TYPE_HEADER, eventType.getBytes(StandardCharsets.UTF_8));
    publicationReplyListener.onMessage(record);
  }

  /** Runs the outbox relay once (all pending rows, also those of other tests). */
  private void relay() {
    outboxRelay.relayPending();
  }

  @Test
  @SuppressWarnings("unchecked")
  void relaySendsEachReplyWithTheRowIdAsCorrelationId() {
    relay(); // leftovers of other tests
    AtomicReference<String> correlationId = new AtomicReference<>();
    when(kafka.send(any(ProducerRecord.class)))
        .thenAnswer(
            call -> {
              correlationId.set(MDC.get(CorrelationIdFilter.MDC_KEY));
              return acknowledged();
            });
    ReplyOutboxEventEntity row =
        replyOutboxRepository.saveAndFlush(
            new ReplyOutboxEventEntity("author", "isbn-mdc", "PublicationAuthorsConfirmed", "{}"));

    relay();

    assertThat(correlationId.get()).isEqualTo("outbox-" + row.getId());
    assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
  }

  /**
   * Every instance of the service runs a relay: the second one waits for the row the first one is
   * sending.
   */
  @Test
  @SuppressWarnings("unchecked")
  void concurrentRelaysSendEachReplyOnce() throws Exception {
    relay(); // leftovers of other tests
    reset(kafka);
    CompletableFuture<SendResult<String, String>> acknowledgement = new CompletableFuture<>();
    when(kafka.send(any(ProducerRecord.class))).thenReturn(acknowledgement);
    replyOutboxRepository.saveAndFlush(
        new ReplyOutboxEventEntity("author", "isbn-relay", "PublicationAuthorsConfirmed", "{}"));

    final CompletableFuture<Integer> first =
        CompletableFuture.supplyAsync(outboxRelay::relayPending);
    verify(kafka, timeout(5000)).send(any(ProducerRecord.class));
    CompletableFuture<Integer> second = CompletableFuture.supplyAsync(outboxRelay::relayPending);
    assertThrows(
        java.util.concurrent.TimeoutException.class, () -> second.get(300, TimeUnit.MILLISECONDS));
    acknowledgement.complete(null);

    assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo(1);
    assertThat(second.get(5, TimeUnit.SECONDS)).isZero();
    verify(kafka, times(1)).send(any(ProducerRecord.class));
  }

  /**
   * Outbox rows inserted for {@code aggregateId} (the key: an ISNI or ISBN), in insertion order.
   */
  private List<OutboxEventEntity> outboxRows(String aggregateId) {
    ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
    verify(outboxRepository, atLeast(0)).saveAndFlush(captor.capture());
    return captor.getAllValues().stream()
        .filter(it -> aggregateId.equals(it.getAggregateId()))
        .toList();
  }

  /** Saga reply rows inserted for {@code aggregateId} (the key: an ISBN), in insertion order. */
  private List<ReplyOutboxEventEntity> replyRows(String aggregateId) {
    ArgumentCaptor<ReplyOutboxEventEntity> captor =
        ArgumentCaptor.forClass(ReplyOutboxEventEntity.class);
    verify(replyOutboxRepository, atLeast(0)).saveAndFlush(captor.capture());
    return captor.getAllValues().stream()
        .filter(it -> aggregateId.equals(it.getAggregateId()))
        .toList();
  }

  private List<String> outboxPayloads(String aggregateId) {
    return outboxRows(aggregateId).stream().map(OutboxEventEntity::getPayload).toList();
  }

  private Long rows(String sql, Object... args) {
    return jdbc.queryForObject(sql, Long.class, args);
  }
}
