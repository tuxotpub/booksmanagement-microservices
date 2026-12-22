package org.tuxotpub.booksmanager.publication.config

import java.util.UUID
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.core.io.ClassPathResource
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator

/** data.sql (run by Boot's SQL init after Flyway) against a fresh database, then a "restart" against the same one. */
class SeedDataScriptTest {

    private val dataSource = DriverManagerDataSource(
        "jdbc:h2:mem:seed-${UUID.randomUUID()};DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;MODE=PostgreSQL",
        "sa",
        ""
    )
    private val jdbc = JdbcTemplate(dataSource)
    private val flyway = Flyway.configure().dataSource(dataSource).schemas("bm", "bm_aud").load()

    private fun seed() =
        ResourceDatabasePopulator(ClassPathResource("data.sql")).execute(dataSource)

    private fun rows(table: String) =
        jdbc.queryForObject("select count(*) from $table", Long::class.java)

    @Test
    fun seedsAnEmptyDatabaseOnlyOnce() {
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1)
        seed()
        assertThat(rows("bm.publication")).isEqualTo(5L)
        assertThat(rows("bm.publication_author")).isEqualTo(9L)
        assertThat(
            jdbc.queryForList(
                "select name || '/' || surname || '/' || email from bm.publication_author where author_isni = '0000000121000040'",
                String::class.java
            )
        ).containsOnly("name4/surname4/surname4@test.com") // copy of author-service's seed
        assertThat(
            jdbc.queryForList(
                "select pa.author_isni from bm.publication_author pa " +
                    "join bm.publication p on p.id = pa.publication_id where p.isbn = 'isbn1'",
                String::class.java
            )
        ).containsExactlyInAnyOrder("0000000121000016", "0000000121000024", "0000000121000032")

        // restart: no pending migration (data kept), the script inserts nothing
        jdbc.update("delete from bm.publication_author where id = 1")
        assertThat(flyway.migrate().migrationsExecuted).isZero()
        seed()
        assertThat(rows("bm.publication")).isEqualTo(5L)
        assertThat(rows("bm.publication_author")).isEqualTo(9L - 1)
    }
}
