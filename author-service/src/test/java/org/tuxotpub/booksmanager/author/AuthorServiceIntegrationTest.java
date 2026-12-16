package org.tuxotpub.booksmanager.author;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import jakarta.validation.ConstraintViolationException;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.grpc.client.GrpcChannelFactory;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.tuxotpub.booksmanager.author.adapter.inbound.messaging.PublicationEventListener;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.AuthorDetailsMessage;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.AuthorPublicationsChangedMessage;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.AuthorPublicationsReplyMessage;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.OutboxEventEntity;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.OutboxJpaRepository;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.OutboxRelay;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.PublicationAuthorsConfirmedMessage;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.PublicationAuthorsRejectedMessage;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.PublicationGrpcClient;
import org.tuxotpub.booksmanager.author.adapter.outbound.persistence.AuthorEntity;
import org.tuxotpub.booksmanager.author.adapter.outbound.persistence.AuthorJpaRepository;
import org.tuxotpub.booksmanager.author.application.port.inbound.PublicationSyncUseCase;
import org.tuxotpub.booksmanager.author.domain.Publication;

/**
 * Full stack against the author-service's own (H2) database, migrated by Flyway (db/migration) and seeded by data.sql.
 * Mutating tests use their own authors (ISNIs from {@link #isni}) and publication ISBNs "isbn1xx" so the seed data
 * stays intact. Requests carry a mock access token ({@code jwt()}, no Keycloak needed).
 * publication-service is the mocked {@link PublicationGrpcClient}: it knows every publication except ISBNs starting
 * with "unknown". The outbox relay doesn't run on its own in tests; {@link #relay} runs it.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AuthorServiceIntegrationTest {

    /** ISNI of the seeded author 1. */
    private static final String SEED_1 = "0000000121000016";
    private static final String SEED_4 = "0000000121000040";

    private static final String ADMIN = "/api/admin/authors";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    /** Records the outbox rows written (the relay deletes them once delivered). */
    @MockitoSpyBean
    private OutboxJpaRepository outboxRepository;

    @Autowired
    private PublicationEventListener publicationEventListener;

    @Autowired
    private OutboxRelay outboxRelay;

    @Autowired
    private PublicationSyncUseCase publicationSync;

    @Autowired
    private AuthorJpaRepository authorJpaRepository;

    @MockitoBean
    private PublicationGrpcClient publicationService;

    private final JwtRequestPostProcessor librarian = jwt().authorities(new SimpleGrantedAuthority("ROLE_LIBRARIAN"));

    /** An ISNI not used by the seed data, one per {@code n}. */
    private static String isni(int n) {
        return String.format("%016d", 990_000_000_000L + n);
    }

    @BeforeEach
    void publicationServiceKnowsAllButUnknownIsbns() {
        reset(publicationService);
        doAnswer(invocation -> {
            AuthorPublicationsChangedMessage message = invocation.getArgument(0);
            Map<Boolean, Set<String>> unknown = message.addedIsbns().stream().collect(Collectors.partitioningBy(
                    isbn -> isbn.startsWith("unknown"), Collectors.toCollection(LinkedHashSet::new)));
            // publication-service answers with its own details of the publications
            Set<Publication> confirmed = unknown.get(false).stream()
                    .map(isbn -> new Publication(isbn, "Confirmed " + isbn, null, null, null))
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            return new AuthorPublicationsReplyMessage(confirmed, unknown.get(true));
        }).when(publicationService).applyAuthorPublicationsChanged(any(), any());
    }

    @Test
    void hibernateValidatesEntitiesBeforeWriting() {
        AuthorEntity entity = new AuthorEntity();
        entity.setIsni("entity-validation");
        entity.setName("n");
        entity.setSurname("x".repeat(256));
        entity.setEmail("entity-validation@x");

        ConstraintViolationException e = assertThrows(ConstraintViolationException.class, () -> authorJpaRepository.saveAndFlush(entity));

        assertThat(e.getConstraintViolations()).extracting(it -> it.getPropertyPath().toString()).containsExactly("surname");
    }

    @Test
    void seededAuthorHasItsPublications() throws Exception {
        mockMvc.perform(get("/api/authors/" + SEED_1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isni", equalTo(SEED_1)))
                .andExpect(jsonPath("$.id").doesNotExist())
                .andExpect(jsonPath("$.email", equalTo("surname1@test.com")))
                .andExpect(jsonPath("$.publications[*].isbn", contains("isbn1", "isbn3", "isbn4")))
                .andExpect(jsonPath("$.publications[*].status", everyItem(equalTo("CONFIRMED"))));
    }

    @Test
    void findAllLoadsPublications() throws Exception {
        mockMvc.perform(get("/api/authors"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.isni == '" + SEED_4 + "')].publications[*].isbn", containsInAnyOrder("isbn2", "isbn5")))
                .andExpect(jsonPath("$.content[*].id").isEmpty());
    }

    @Test
    void listsArePagedByIsni() throws Exception {
        // seed ISNIs are the lowest, so authors of other tests come after them
        mockMvc.perform(get("/api/authors?page=1&size=2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].isni", contains("0000000121000032", SEED_4)))
                .andExpect(jsonPath("$.content[1].publications[*].isbn", containsInAnyOrder("isbn2", "isbn5")))
                .andExpect(jsonPath("$.totalElements", greaterThanOrEqualTo(5)));
    }

    @Test
    void listsAreSorted() throws Exception {
        // only the seed authors (filtered by email) are known, other tests add theirs
        String seedIsnis = "$.content[?(@.email =~ /surname[1-5]@test\\.com/)].isni";
        mockMvc.perform(get("/api/authors?sort=surname,desc&size=100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(seedIsnis, contains("0000000121000059", SEED_4, "0000000121000032", "0000000121000024", "0000000121000016")));
        mockMvc.perform(get("/api/authors?sort=email&size=100"))
                .andExpect(jsonPath(seedIsnis, contains("0000000121000016", "0000000121000024", "0000000121000032", SEED_4, "0000000121000059")));
    }

    @Test
    void anUnknownSortIsABadRequest() throws Exception {
        mockMvc.perform(get("/api/authors?sort=id"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field", equalTo("sort")));
    }

    @Test
    void aPageBeyondTheEndIsEmpty() throws Exception {
        mockMvc.perform(get("/api/authors?page=1000000&size=100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.totalElements", greaterThanOrEqualTo(5)));
    }

    @Test
    void aPageOutOfRangeIsABadRequest() throws Exception {
        mockMvc.perform(get("/api/authors?size=101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field", equalTo("size")));
    }

    @Test
    void createUpdateDelete() throws Exception {
        String isni = isni(1);
        mockMvc.perform(post(ADMIN).with(librarian).contentType(MediaType.APPLICATION_JSON).content("""
                        {"isni":"%s","name":"new","surname":"author","email":"crud@test.com",
                         "publications":[{"isbn":"isbn100","title":"T100"},{"isbn":"isbn101","title":"T101"}]}
                        """.formatted(isni)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isni", equalTo(isni)))
                .andExpect(jsonPath("$.publications[*].isbn", containsInAnyOrder("isbn100", "isbn101")))
                .andExpect(jsonPath("$.publications[*].title", containsInAnyOrder("T100", "T101")))
                .andExpect(jsonPath("$.publications[*].status", everyItem(equalTo("PENDING")))); // until confirmed
        long id = idOf(isni);
        assertThat(rows("select count(*) from bm.author_publication where author_id = ?", id)).isEqualTo(2L);

        // keep 101, drop 100, add 102
        mockMvc.perform(put(ADMIN).with(librarian).contentType(MediaType.APPLICATION_JSON).content("""
                        {"isni":"%s","name":"renamed","surname":"author","email":"crud@test.com",
                         "publications":[{"isbn":"isbn101","title":"ignored: kept"},{"isbn":"isbn102","title":"T102"}]}
                        """.formatted(isni)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name", equalTo("renamed")))
                .andExpect(jsonPath("$.publications[*].isbn", containsInAnyOrder("isbn101", "isbn102")));
        mockMvc.perform(get("/api/authors/email/crud@test.com"))
                .andExpect(jsonPath("$.publications[*].isbn", contains("isbn101", "isbn102")))
                .andExpect(jsonPath("$.publications[*].title", contains("T101", "T102"))); // the stored copy of 101 stays

        // audited (envers)
        assertThat(rows("select count(*) from bm_aud.author_aud where id = ? and isni = ?", id, isni)).isEqualTo(2L);
        assertThat(rows("select count(*) from bm_aud.author_publication_aud where revtype = 0 and author_id = ?", id))
                .isEqualTo(3L); // 100, 101, 102 added
        assertThat(rows("select count(*) from bm_aud.author_publication_aud where revtype = 2 and id in "
                + "(select id from bm_aud.author_publication_aud where author_id = ?)", id))
                .isEqualTo(1L); // 100 removed

        mockMvc.perform(delete(ADMIN + "/" + isni).with(librarian)).andExpect(status().isOk());
        mockMvc.perform(get("/api/authors/" + isni)).andExpect(status().isNotFound());
        assertThat(rows("select count(*) from bm.author_publication where author_id = ?", id)).isZero();

        // outbox: one event per change of the publication references (or of the details), in commit order, keyed by the ISNI
        String details = "\"surname\":\"author\",\"email\":\"crud@test.com\"";
        assertThat(outboxPayloads(isni)).containsExactly(
                "{\"isni\":\"%s\",\"name\":\"new\",%s,\"addedIsbns\":[\"isbn100\",\"isbn101\"],\"removedIsbns\":[],\"keptIsbns\":[]}"
                        .formatted(isni, details),
                // renamed: the kept reference 101 gets the new name too
                "{\"isni\":\"%s\",\"name\":\"renamed\",%s,\"addedIsbns\":[\"isbn102\"],\"removedIsbns\":[\"isbn100\"],\"keptIsbns\":[\"isbn101\"]}"
                        .formatted(isni, details),
                "{\"isni\":\"%s\",\"name\":\"renamed\",%s,\"addedIsbns\":[],\"removedIsbns\":[\"isbn101\",\"isbn102\"],\"keptIsbns\":[]}"
                        .formatted(isni, details));
        assertThat(outboxRows(isni))
                .allMatch(it -> it.getAggregateType().equals("author") && it.getType().equals("AuthorPublicationsChanged"));
        assertThat(outboxRows(Long.toString(id))).isEmpty(); // the database id never leaves the service
        // kept until the relay has delivered them
        assertThat(rows("select count(*) from bm.outbox where aggregateid = ?", isni)).isEqualTo(3L);
        assertThat(jdbc.queryForList("select seq from bm.outbox where aggregateid = ? order by created_at", Long.class, isni))
                .isSorted();
    }

    @Test
    void updateWithoutReferenceOrDetailChangeWritesNoOutboxEvent() throws Exception {
        String isni = createAuthor(isni(2), "noevent@test.com", "isbn130");
        String body = "{\"isni\":\"%s\",\"name\":\"%s\",\"surname\":\"s\",\"email\":\"noevent@test.com\",\"publications\":[{\"isbn\":\"isbn130\",\"title\":\"T\"}]}";
        mockMvc.perform(put(ADMIN).with(librarian).contentType(MediaType.APPLICATION_JSON).content(body.formatted(isni, "n")))
                .andExpect(status().isOk());
        assertThat(outboxPayloads(isni)).hasSize(1); // only the create

        // a changed detail is published for the kept references
        mockMvc.perform(put(ADMIN).with(librarian).contentType(MediaType.APPLICATION_JSON).content(body.formatted(isni, "renamed")))
                .andExpect(status().isOk());
        assertThat(outboxPayloads(isni)).last().isEqualTo(
                "{\"isni\":\"%s\",\"name\":\"renamed\",\"surname\":\"s\",\"email\":\"noevent@test.com\",\"addedIsbns\":[],\"removedIsbns\":[],\"keptIsbns\":[\"isbn130\"]}"
                        .formatted(isni));
    }

    @Test
    void publicationEventsUpdateTheAuthorsWithoutEcho() throws Exception {
        String isni = createAuthor(isni(3), "sync@test.com", "isbn120");
        String unknown = isni(99);

        // publication isbn121 now lists this author (and an unknown one), publication isbn120 no longer does
        publicationEvent("{\"isbn\":\"isbn121\",\"title\":\"Title 121\",\"releaseDate\":\"2020-01-02\",\"addedIsnis\":[\"%s\",\"%s\"],\"removedIsnis\":[]}"
                .formatted(isni, unknown));
        publicationEvent("{\"isbn\":\"isbn120\",\"addedIsnis\":[],\"removedIsnis\":[\"%s\"]}".formatted(isni));
        publicationEvent("{\"isbn\":\"isbn121\",\"title\":\"Title 121\",\"releaseDate\":\"2020-01-02\",\"addedIsnis\":[\"%s\"],\"removedIsnis\":[]}"
                .formatted(isni)); // redelivery

        mockMvc.perform(get("/api/authors/" + isni))
                .andExpect(jsonPath("$.publications[*].isbn", contains("isbn121")))
                .andExpect(jsonPath("$.publications[0].title", equalTo("Title 121")))
                .andExpect(jsonPath("$.publications[0].releaseDate", equalTo("02.01.2020")))
                .andExpect(jsonPath("$.publications[*].status", contains("CONFIRMED"))); // linked by the other side: confirmed
        assertThat(outboxPayloads(isni)).hasSize(1); // only the create: synced changes are not published back

        // saga replies for isbn121 (keyed by it): confirm this author, reject the unknown one; redelivery confirms again
        String confirmed = "{\"isbn\":\"isbn121\",\"confirmedIsnis\":[\"%1$s\"],\"authors\":[{\"isni\":\"%1$s\",\"name\":\"n\",\"surname\":\"s\",\"email\":\"sync@test.com\"}]}"
                .formatted(isni);
        assertThat(outboxRows("isbn121"))
                .extracting(OutboxEventEntity::getType, OutboxEventEntity::getPayload)
                .containsExactly(
                        tuple("PublicationAuthorsConfirmed", confirmed),
                        tuple("PublicationAuthorsRejected", "{\"isbn\":\"isbn121\",\"rejectedIsnis\":[\"%s\"]}".formatted(unknown)),
                        tuple("PublicationAuthorsConfirmed", confirmed));

        // publication isbn121 was renamed: the author's copy follows
        publicationEvent("{\"isbn\":\"isbn121\",\"title\":\"Renamed 121\",\"keptIsnis\":[\"%s\"]}".formatted(isni));
        mockMvc.perform(get("/api/authors/" + isni))
                .andExpect(jsonPath("$.publications[0].title", equalTo("Renamed 121")))
                .andExpect(jsonPath("$.publications[0].releaseDate").doesNotExist());
    }

    @Test
    void theRelayDeliversTheOutboxAndAppliesTheSagaReply() throws Exception {
        String isni = createAuthor(isni(4), "saga@test.com", "isbn140", "unknown-isbn141", "unknown-isbn142");
        List<OutboxEventEntity> created = outboxRows(isni);
        assertThat(created).hasSize(1);

        relay();
        relay(); // nothing left: no second call

        // publication-service linked 140 (confirmed) and doesn't know 141 and 142: the compensation removes them
        verify(publicationService).applyAuthorPublicationsChanged(
                new AuthorPublicationsChangedMessage(isni, "n", "s", "saga@test.com",
                        List.of("isbn140", "unknown-isbn141", "unknown-isbn142"), List.of(), List.of()),
                "outbox-" + created.getFirst().getId()); // publication-service logs the call under this correlation id
        mockMvc.perform(get("/api/authors/" + isni))
                .andExpect(jsonPath("$.publications[*].isbn", contains("isbn140")))
                .andExpect(jsonPath("$.publications[*].title", contains("Confirmed isbn140"))) // publication-service's details
                .andExpect(jsonPath("$.publications[*].status", contains("CONFIRMED")));
        assertThat(rows("select count(*) from bm.outbox where aggregateid = ?", isni)).isZero(); // delivered
        assertThat(outboxPayloads(isni)).hasSize(1); // only the create: the reply publishes nothing
        assertThat(rows("select count(*) from bm_aud.author_publication_aud where revtype = 2 and id in "
                + "(select id from bm_aud.author_publication_aud where author_id = ?)", idOf(isni))).isEqualTo(2L);
    }

    @Test
    void theRelaySendsTheSagaRepliesToPublicationService() throws Exception {
        String isni = createAuthor(isni(9), "replies@test.com", "isbn161");
        publicationEvent("{\"isbn\":\"isbn160\",\"title\":\"T160\",\"addedIsnis\":[\"%s\",\"%s\"],\"removedIsnis\":[]}".formatted(isni, isni(97)));

        relay();

        verify(publicationService).confirmPublicationAuthors(eq(new PublicationAuthorsConfirmedMessage("isbn160", List.of(isni),
                List.of(new AuthorDetailsMessage(isni, "n", "s", "replies@test.com")))), any());
        verify(publicationService).rejectPublicationAuthors(eq(new PublicationAuthorsRejectedMessage("isbn160", List.of(isni(97)))), any());
        assertThat(rows("select count(*) from bm.outbox where aggregateid = 'isbn160'")).isZero();
    }

    @Test
    void anUndeliveredEventStaysUntilTheNextRun() throws Exception {
        String isni = createAuthor(isni(10), "outage@test.com", "isbn170");
        doThrow(Status.UNAVAILABLE.asRuntimeException()).when(publicationService).applyAuthorPublicationsChanged(any(), any());

        relay(); // publication-service down (the client's retries and circuit breaker gave up): kept, in order

        assertThat(rows("select count(*) from bm.outbox where aggregateid = ?", isni)).isEqualTo(1L);
        mockMvc.perform(get("/api/authors/" + isni)).andExpect(jsonPath("$.publications[*].status", contains("PENDING")));

        publicationServiceKnowsAllButUnknownIsbns(); // back again
        relay();

        assertThat(rows("select count(*) from bm.outbox where aggregateid = ?", isni)).isZero();
        mockMvc.perform(get("/api/authors/" + isni)).andExpect(jsonPath("$.publications[*].status", contains("CONFIRMED")));
    }

    @Test
    void theGrpcClientIsConfiguredFromTheProperties(
            @Autowired CircuitBreakerRegistry circuitBreakers,
            @Autowired RetryRegistry retries,
            @Autowired GrpcChannelFactory channels) {
        CircuitBreakerConfig config = circuitBreakers.circuitBreaker(PublicationGrpcClient.CIRCUIT_BREAKER).getCircuitBreakerConfig();
        assertThat(config.getSlidingWindowType()).isEqualTo(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED);
        assertThat(config.getSlidingWindowSize()).isEqualTo(10);
        assertThat(config.getFailureRateThreshold()).isEqualTo(50f);
        assertThat(config.getRecordExceptionPredicate().test(Status.UNAVAILABLE.asRuntimeException())).isTrue();
        assertThat(config.getRecordExceptionPredicate().test(Status.INVALID_ARGUMENT.asRuntimeException())).isFalse();

        RetryConfig retry = retries.retry(PublicationGrpcClient.RETRY).getRetryConfig();
        assertThat(retry.getMaxAttempts()).isEqualTo(4);
        assertThat(retry.getIntervalBiFunction().apply(1, null)).isEqualTo(200L);
        assertThat(retry.getIntervalBiFunction().apply(2, null)).isEqualTo(400L);
        assertThat(retry.getExceptionPredicate().test(Status.ABORTED.asRuntimeException())).isTrue();
        assertThat(retry.getExceptionPredicate().test(Status.INVALID_ARGUMENT.asRuntimeException())).isFalse();

        ManagedChannel channel = channels.createChannel("publication-service");
        try {
            assertThat(channel.authority()).isEqualTo("localhost:9090");
        } finally {
            channel.shutdownNow();
        }
    }

    @Test
    void idIsNotPartOfTheApi() throws Exception {
        mockMvc.perform(post(ADMIN).with(librarian).contentType(MediaType.APPLICATION_JSON).content(
                        "{\"id\":1,\"isni\":\"%s\",\"name\":\"n\",\"surname\":\"s\",\"email\":\"dup@test.com\"}".formatted(isni(5))))
                .andExpect(status().isBadRequest()); // unknown property
    }

    @Test
    void isniIsRequiredAndUnique() throws Exception {
        mockMvc.perform(post(ADMIN).with(librarian).contentType(MediaType.APPLICATION_JSON).content(
                        "{\"name\":\"n\",\"surname\":\"s\",\"email\":\"noisni@test.com\",\"publications\":[{\"isbn\":\"isbn1\",\"title\":\"T\"}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", equalTo("isni: must not be blank")));
        mockMvc.perform(post(ADMIN).with(librarian).contentType(MediaType.APPLICATION_JSON).content(
                        "{\"isni\":\" %s \",\"name\":\"n\",\"surname\":\"s\",\"email\":\"dupisni@test.com\",\"publications\":[{\"isbn\":\"isbn1\",\"title\":\"T\"}]}"
                                .formatted(SEED_1)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", equalTo("An author with ISNI " + SEED_1 + " already exists.")));
    }

    @Test
    void updateOfAnUnknownIsniIsNotFound() throws Exception {
        mockMvc.perform(put(ADMIN).with(librarian).contentType(MediaType.APPLICATION_JSON).content(
                        "{\"isni\":\"%s\",\"name\":\"ghost\",\"surname\":\"s\",\"email\":\"ghost@test.com\",\"publications\":[{\"isbn\":\"isbn1\",\"title\":\"T\"}]}"
                                .formatted(isni(6))))
                .andExpect(status().isNotFound());
    }

    @Test
    void aPublicationIsRequired() throws Exception {
        mockMvc.perform(post(ADMIN).with(librarian).contentType(MediaType.APPLICATION_JSON).content(
                        "{\"isni\":\"%s\",\"name\":\"n\",\"surname\":\"s\",\"email\":\"nobooks@test.com\",\"publications\":[]}"
                                .formatted(isni(11))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", equalTo("publications: must not be empty")));
    }

    @Test
    void duplicateIsbnsAreCollapsed() throws Exception {
        mockMvc.perform(post(ADMIN).with(librarian).contentType(MediaType.APPLICATION_JSON).content(
                        "{\"isni\":\"%s\",\"name\":\"n\",\"surname\":\"s\",\"email\":\"dups@test.com\",\"publications\":[{\"isbn\":\"isbn110\",\"title\":\"T\"},{\"isbn\":\"isbn110\",\"title\":\"T\"}]}"
                                .formatted(isni(7))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publications", hasSize(1)));
    }

    @Test
    void schemaIsMigratedByFlyway() {
        assertThat(jdbc.queryForList(
                "select version from bm.flyway_schema_history where type = 'SQL' and success order by installed_rank",
                String.class))
                .containsExactly("1", "2", "3", "4", "5", "6", "7");
    }

    @Test
    void openApiDocs() throws Exception {
        mockMvc.perform(get("/v3/api-docs/catalog")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/authors/{isni}']").exists())
                .andExpect(jsonPath("$.paths['/api/authors/publication/{isbn}']").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/admin/authors']").doesNotExist())
                .andExpect(jsonPath("$.components.schemas.AuthorDto.properties.id").doesNotExist())
                .andExpect(jsonPath("$.info.version").isNotEmpty())
                .andExpect(jsonPath("$.paths['/api/authors/{isni}'].get.security").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/authors/{isni}'].get.responses['401']").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/authors/me']").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/authors/email/{email}'].get.security").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/authors/email/{email}'].get.responses['401']").doesNotExist());
        mockMvc.perform(get("/v3/api-docs/admin").with(librarian)).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/authors/{isni}']").doesNotExist())
                .andExpect(jsonPath("$.components.securitySchemes.bearer-jwt.scheme").value("bearer"))
                .andExpect(jsonPath("$.paths['/api/admin/authors'].put.security[0].bearer-jwt").exists())
                .andExpect(jsonPath("$.paths['/api/admin/authors'].put.responses['401'].content['application/problem+json']").exists())
                .andExpect(jsonPath("$.paths['/api/admin/authors'].put.responses['400']").exists())
                .andExpect(jsonPath("$.paths['/api/admin/authors/{isni}'].delete.security[0].bearer-jwt").exists());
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
        mockMvc.perform(get("/api/authors/" + isni))
                .andExpect(jsonPath("$.publications[*].status", contains("PENDING", "PENDING")));

        // the other service linked 150 (the relay applies its answer); a stale rejection of the confirmed 150 changes nothing
        publicationSync.onAuthorPublicationsConfirmed(isni, Set.of(new Publication("isbn150", "Confirmed", null, null, null)));
        publicationSync.onAuthorPublicationsConfirmed(isni, Set.of(new Publication("isbn150", "Confirmed", null, null, null))); // redelivery
        publicationSync.onAuthorPublicationsRejected(isni, Set.of("isbn150"));

        mockMvc.perform(get("/api/authors/" + isni))
                .andExpect(jsonPath("$.publications[*].isbn", contains("isbn150", "isbn151")))
                .andExpect(jsonPath("$.publications[*].status", contains("CONFIRMED", "PENDING")));
        assertThat(outboxPayloads(isni)).hasSize(1); // only the create: replies are not answered
        assertThat(rows("select count(*) from bm_aud.author_publication_aud where revtype = 1 and status = 'CONFIRMED' "
                + "and author_id = ?", idOf(isni))).isEqualTo(1L); // the status change is audited
    }

    @Test
    void anonymousUsersCanReadButNotChange() throws Exception {
        mockMvc.perform(get("/api/authors/" + SEED_1)).andExpect(status().isOk());
        mockMvc.perform(get("/api/authors/email/surname1@test.com")).andExpect(status().isOk());
        mockMvc.perform(post(ADMIN).contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"anon@test.com\"}")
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
        JwtRequestPostProcessor user = jwt().jwt(it -> it.subject("someone")); // a valid token, but no realm role
        mockMvc.perform(get("/api/authors/" + SEED_1).with(user)).andExpect(status().isOk());
        mockMvc.perform(put(ADMIN).with(user).contentType(MediaType.APPLICATION_JSON).content(
                        "{\"isni\":\"%s\",\"name\":\"hacked\",\"surname\":\"surname1\",\"email\":\"surname1@test.com\"}".formatted(SEED_1)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
        mockMvc.perform(post(ADMIN).with(user).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete(ADMIN + "/" + SEED_1).with(user)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/authors/email/surname1@test.com").with(user)).andExpect(status().isOk());
        mockMvc.perform(get("/api/authors/" + SEED_1)).andExpect(jsonPath("$.name", equalTo("name1")));
    }

    @Test
    void unknownProperty_is400WithoutParserInternals() throws Exception {
        mockMvc.perform(post(ADMIN).with(librarian).contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", equalTo("Failed to read request")))
                .andExpect(content().string(not(containsString("jackson"))))
                .andExpect(content().string(not(containsString("password"))));
    }

    @Test
    void errorResponseIsAProblemWithTheCorrelationId() throws Exception {
        mockMvc.perform(get("/api/authors/" + isni(98)).header("X-Request-Id", "it-123"))
                .andExpect(status().isNotFound())
                .andExpect(header().string("X-Request-Id", "it-123"))
                .andExpect(jsonPath("$.correlationId", equalTo("it-123")))
                .andExpect(jsonPath("$.instance", equalTo("/api/authors/" + isni(98))));
    }

    /** Creates an author through the API; returns its ISNI. */
    private String createAuthor(String isni, String email, String... isbns) throws Exception {
        String refs = Arrays.stream(isbns).map(it -> "{\"isbn\":\"" + it + "\",\"title\":\"T\"}").collect(Collectors.joining(", "));
        mockMvc.perform(post(ADMIN).with(librarian).contentType(MediaType.APPLICATION_JSON).content(
                        "{\"isni\":\"%s\",\"name\":\"n\",\"surname\":\"s\",\"email\":\"%s\",\"publications\":[%s]}"
                                .formatted(isni, email, refs)))
                .andExpect(status().isOk());
        return isni;
    }

    /** Database id of the author {@code isni} (internal, for SQL checks only). */
    private long idOf(String isni) {
        return jdbc.queryForObject("select id from bm.author where isni = ?", Long.class, isni);
    }

    private void publicationEvent(String json) {
        ConsumerRecord<String, String> record = new ConsumerRecord<>(PublicationEventListener.TOPIC, 0, 0L, null, json);
        record.headers().add(PublicationEventListener.EVENT_TYPE_HEADER, "PublicationAuthorsChanged".getBytes(StandardCharsets.UTF_8));
        publicationEventListener.onMessage(record);
    }

    /** Runs the outbox relay once (all pending rows, also those of other tests). */
    private void relay() {
        outboxRelay.relayPending();
    }

    /** Outbox rows inserted for {@code aggregateId} (the key: an ISNI or ISBN), in insertion order. */
    private List<OutboxEventEntity> outboxRows(String aggregateId) {
        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxRepository, atLeast(0)).saveAndFlush(captor.capture());
        return captor.getAllValues().stream().filter(it -> aggregateId.equals(it.getAggregateId())).toList();
    }

    private List<String> outboxPayloads(String aggregateId) {
        return outboxRows(aggregateId).stream().map(OutboxEventEntity::getPayload).toList();
    }

    private Long rows(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }
}
