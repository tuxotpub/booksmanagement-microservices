package org.tuxotpub.booksmanager.publication

import org.flywaydb.core.Flyway
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.hasItem
import org.hamcrest.Matchers.not
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.tuxotpub.booksmanager.publication.application.port.inbound.PublicationCommandUseCase
import org.tuxotpub.booksmanager.publication.domain.Isbn
import org.tuxotpub.booksmanager.publication.domain.publicationOf

/**
 * Which database answers with a read replica. The "replica" is a second H2 database that never gets
 * the primary's changes (an endless lag) and holds one publication the primary doesn't have.
 */
@SpringBootTest(
    properties = [
        "booksmanager.datasource.replica.enabled=true",
        "booksmanager.datasource.replica.url=" + PublicationReadReplicaIntegrationTest.REPLICA_URL
    ]
)
@AutoConfigureMockMvc
class PublicationReadReplicaIntegrationTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var publications: PublicationCommandUseCase

    companion object {
        const val REPLICA_URL =
            "jdbc:h2:mem:publication_replica;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;MODE=PostgreSQL"

        private const val SEED_1 = "isbn1"
        private const val ON_REPLICA = "replica-it-1"

        @JvmStatic
        @BeforeAll
        fun createTheReplica() {
            val replica = DriverManagerDataSource(REPLICA_URL, "sa", "")
            Flyway.configure().dataSource(replica).schemas("bm", "bm_aud").load().migrate()
            JdbcTemplate(replica)
                .update("insert into bm.publication (isbn, title) values (?, 't')", ON_REPLICA)
        }
    }

    @Test
    fun anonymousListsReadFromTheReplica() {
        mockMvc.perform(get("/api/books"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.content[*].isbn", contains(ON_REPLICA)))
    }

    @Test
    fun signedInUsersReadFromThePrimary() {
        mockMvc.perform(get("/api/books").with(jwt()))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.content[*].isbn", hasItem(SEED_1)))
            .andExpect(jsonPath("$.content[*].isbn", not(hasItem(ON_REPLICA))))
    }

    @Test
    fun cachedSingleReadsComeFromThePrimary() {
        mockMvc.perform(get("/api/books/$SEED_1")).andExpect(status().isOk)
        mockMvc.perform(get("/api/books/$ON_REPLICA")).andExpect(status().isNotFound)
    }

    @Test
    fun writesGoToThePrimary() {
        val isbn = "replica-it-2"
        publications.save(publicationOf(isbn = isbn, title = "t"))

        mockMvc.perform(get("/api/books/$isbn")).andExpect(status().isOk)
        mockMvc.perform(get("/api/books"))
            .andExpect(jsonPath("$.content[*].isbn", not(hasItem(isbn))))
        publications.deleteByIsbn(Isbn(isbn))
    }
}
