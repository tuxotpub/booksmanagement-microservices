package org.tuxotpub.booksmanager.author;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.web.servlet.MockMvc;
import org.tuxotpub.booksmanager.author.application.port.inbound.AuthorCommandUseCase;
import org.tuxotpub.booksmanager.author.domain.Author;
import org.tuxotpub.booksmanager.author.domain.Isni;

/**
 * Which database answers with a read replica. The "replica" is a second H2 database that never gets
 * the primary's changes (an endless lag) and holds one author the primary doesn't have.
 */
@SpringBootTest(
    properties = {
      "booksmanager.datasource.replica.enabled=true",
      "booksmanager.datasource.replica.url=" + AuthorReadReplicaIntegrationTest.REPLICA_URL
    })
@AutoConfigureMockMvc
class AuthorReadReplicaIntegrationTest {

  static final String REPLICA_URL =
      "jdbc:h2:mem:author_replica;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;MODE=PostgreSQL";

  private static final String SEED_1 = "0000000121000016";
  private static final String ON_REPLICA = "replica-it-1";

  @Autowired private MockMvc mockMvc;

  @Autowired private AuthorCommandUseCase authors;

  @BeforeAll
  static void createTheReplica() {
    DriverManagerDataSource replica = new DriverManagerDataSource(REPLICA_URL, "sa", "");
    Flyway.configure().dataSource(replica).schemas("bm", "bm_aud").load().migrate();
    new JdbcTemplate(replica)
        .update(
            "insert into bm.author (isni, name, surname, email) values (?, 'n', 's', 'replica@x')",
            ON_REPLICA);
  }

  @Test
  void anonymousListsAndLookupsReadFromTheReplica() throws Exception {
    mockMvc
        .perform(get("/api/authors"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].isni", contains(ON_REPLICA)));
    mockMvc
        .perform(get("/api/authors/email/replica@x"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.isni").value(ON_REPLICA));
  }

  @Test
  void signedInUsersReadFromThePrimary() throws Exception {
    mockMvc
        .perform(get("/api/authors").with(jwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].isni", hasItem(SEED_1)))
        .andExpect(jsonPath("$.content[*].isni", not(hasItem(ON_REPLICA))));
  }

  @Test
  void cachedSingleReadsComeFromThePrimary() throws Exception {
    mockMvc.perform(get("/api/authors/" + SEED_1)).andExpect(status().isOk());
    mockMvc.perform(get("/api/authors/" + ON_REPLICA)).andExpect(status().isNotFound());
  }

  @Test
  void writesGoToThePrimary() throws Exception {
    Isni isni = new Isni("replica-it-2");
    authors.save(Author.builder().isni(isni).name("n").surname("s").email("write@x").build());

    mockMvc.perform(get("/api/authors/" + isni.value())).andExpect(status().isOk());
    mockMvc
        .perform(get("/api/authors"))
        .andExpect(jsonPath("$.content[*].isni", not(hasItem(isni.value()))));
    authors.deleteByIsni(isni);
  }
}
