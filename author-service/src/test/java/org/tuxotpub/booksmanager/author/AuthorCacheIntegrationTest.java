package org.tuxotpub.booksmanager.author;

import static org.assertj.core.api.Assertions.assertThat;
import static org.tuxotpub.booksmanager.author.domain.TestPublications.publication;

import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.tuxotpub.booksmanager.author.adapter.inbound.web.AuthorCatalogController;
import org.tuxotpub.booksmanager.author.adapter.inbound.web.AuthorDto;
import org.tuxotpub.booksmanager.author.application.port.inbound.AuthorCommandUseCase;
import org.tuxotpub.booksmanager.author.application.port.inbound.PublicationSyncUseCase;
import org.tuxotpub.booksmanager.author.domain.Author;
import org.tuxotpub.booksmanager.author.domain.Isni;

/** The caching annotations with an in-memory cache instead of Redis. */
@SpringBootTest(properties = "spring.cache.type=simple")
class AuthorCacheIntegrationTest {

  private static final Isni ISNI = new Isni("cache-it-1");

  @Autowired private AuthorCatalogController catalog;

  @Autowired private AuthorCommandUseCase authors;

  @Autowired private PublicationSyncUseCase publicationSync;

  @Autowired private CacheManager cacheManager;

  @Autowired private TransactionTemplate transaction;

  @BeforeEach
  void createAndCacheTheAuthor() {
    authors.save(author("before"));
    catalog.findByIsni(" " + ISNI.value() + " ");
    assertThat(cached()).isNotNull();
  }

  @AfterEach
  void deleteTheAuthor() {
    authors.deleteByIsni(ISNI);
    assertThat(cached()).isNull();
  }

  @Test
  void readsTheChangedAuthorAfterAnUpdate() {
    authors.update(author("after"));

    assertThat(cached()).isNull();
    assertThat(catalog.findByIsni(ISNI.value()).name()).isEqualTo("after");
  }

  @Test
  void evictsAfterChangesOfTheSaga() {
    publicationSync.onPublicationAuthorsChanged(
        publication("cache-it-isbn"), Set.of(ISNI), Set.of(), Set.of());

    assertThat(catalog.findByIsni(ISNI.value()).publications()).hasSize(1);
  }

  /** In code: {@code @Transactional} would include the set-up and the checks after the rollback. */
  @Test
  void keepsTheEntryUntilTheCommit() {
    transaction.executeWithoutResult(
        status -> {
          authors.update(author("rolled back"));
          assertThat(cached()).isNotNull();
          status.setRollbackOnly();
        });

    assertThat(cached()).isNotNull();
    assertThat(catalog.findByIsni(ISNI.value()).name()).isEqualTo("before");
  }

  private AuthorDto cached() {
    return cacheManager
        .getCache(AuthorCatalogController.CACHE)
        .get(ISNI.value(), AuthorDto.class);
  }

  private static Author author(String name) {
    return Author.builder().isni(ISNI).name(name).surname("s").email("cache-it@x").build();
  }
}
