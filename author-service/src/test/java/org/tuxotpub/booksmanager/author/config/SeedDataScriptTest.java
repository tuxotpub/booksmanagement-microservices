package org.tuxotpub.booksmanager.author.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

/** data.sql (run by Boot's SQL init after Flyway) against a fresh database, then a "restart" against the same one. */
class SeedDataScriptTest {

    private final DriverManagerDataSource dataSource = new DriverManagerDataSource(
            "jdbc:h2:mem:seed-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE", "sa", "");
    private final JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    private final Flyway flyway = Flyway.configure().dataSource(dataSource).schemas("bm", "bm_aud").load();

    private void seed() {
        new ResourceDatabasePopulator(new ClassPathResource("data.sql")).execute(dataSource);
    }

    private Long rows(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Long.class);
    }

    @Test
    void seedsAnEmptyDatabaseOnlyOnce() {
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(7);
        seed();
        assertThat(rows("bm.author")).isEqualTo(5L);
        assertThat(rows("bm.author_publication")).isEqualTo(9L);
        assertThat(jdbc.queryForList("select title || '/' || description || '/' || release_date from bm.author_publication "
                        + "where publication_isbn = 'isbn2'", String.class))
                .containsOnly("title2/desc2/2014-05-01"); // copy of publication-service's seed
        assertThat(jdbc.queryForList(
                "select ap.publication_isbn from bm.author_publication ap join bm.author a on a.id = ap.author_id "
                        + "where a.isni = '0000000121000016'",
                String.class))
                .containsExactlyInAnyOrder("isbn1", "isbn3", "isbn4");

        // restart: no pending migration (data kept), the script inserts nothing
        jdbc.update("delete from bm.author_publication where id = 1");
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        seed();
        assertThat(rows("bm.author")).isEqualTo(5L);
        assertThat(rows("bm.author_publication")).isEqualTo(9L - 1);
    }

    @Test
    void givesSeedReferencesStoredBeforeV7TheirDetails() {
        flyway.migrate();
        seed();
        jdbc.update("update bm.author_publication set title = null, description = null, release_date = null");

        seed();

        assertThat(rows("bm.author_publication")).isEqualTo(9L);
        assertThat(jdbc.queryForObject("select count(*) from bm.author_publication where title is null", Long.class)).isZero();
        assertThat(jdbc.queryForList("select distinct title || '/' || description || '/' || release_date "
                        + "from bm.author_publication where publication_isbn = 'isbn4'", String.class))
                .containsExactly("title4/desc4/2011-08-01");
    }

    @Test
    void givesSeedAuthorsStoredBeforeV3TheirIsni() {
        flyway.migrate();
        seed();
        jdbc.update("update bm.author set isni = null");
        jdbc.update("insert into bm.author (name, email) values ('other', 'other@test.com')");

        seed();

        assertThat(jdbc.queryForObject("select isni from bm.author where email = 'surname5@test.com'", String.class))
                .isEqualTo("0000000121000059");
        assertThat(jdbc.queryForObject("select isni from bm.author where email = 'other@test.com'", String.class))
                .isNull();
    }
}
