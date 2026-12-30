package org.tuxotpub.booksmanager.author;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.tuxotpub.booksmanager.author.adapter.inbound.web.AuthorCatalogController;
import org.tuxotpub.booksmanager.author.application.port.inbound.AuthorCommandUseCase;
import org.tuxotpub.booksmanager.author.domain.Author;
import org.tuxotpub.booksmanager.author.domain.Isni;

/** The cache is on, but Redis is down (nothing listens on port 1): the service works without it. */
@SpringBootTest(properties = {"spring.cache.type=redis", "spring.data.redis.port=1"})
class AuthorCacheWithoutRedisTest {

  private static final Isni ISNI = new Isni("cache-down-1");

  @Autowired private AuthorCatalogController catalog;

  @Autowired private AuthorCommandUseCase authors;

  @Test
  void readsAndWritesWithoutRedis() {
    authors.save(
        Author.builder().isni(ISNI).name("n").surname("s").email("cache-down@x").build());

    assertThat(catalog.findByIsni(ISNI.value()).name()).isEqualTo("n");
    authors.deleteByIsni(ISNI);
  }
}
