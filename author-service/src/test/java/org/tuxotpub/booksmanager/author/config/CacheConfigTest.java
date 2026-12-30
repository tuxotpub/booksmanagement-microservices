package org.tuxotpub.booksmanager.author.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.cache.RedisCacheManager.RedisCacheManagerBuilder;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import org.tuxotpub.booksmanager.author.adapter.inbound.web.AuthorCatalogController;
import org.tuxotpub.booksmanager.author.adapter.inbound.web.AuthorDto;
import org.tuxotpub.booksmanager.author.adapter.inbound.web.PublicationRefDto;
import org.tuxotpub.booksmanager.author.domain.ReferenceStatus;
import tools.jackson.databind.json.JsonMapper;

class CacheConfigTest {

  @Test
  void storesAuthorsAsJson() {
    RedisCacheManagerBuilder builder =
        RedisCacheManager.builder(mock(RedisConnectionFactory.class));
    new CacheConfig().authorCacheCustomizer(new JsonMapper()).customize(builder);
    SerializationPair<Object> values =
        builder
            .getCacheConfigurationFor(AuthorCatalogController.CACHE)
            .orElseThrow()
            .getValueSerializationPair();
    AuthorDto author =
        new AuthorDto(
            "isni1",
            "n",
            "s",
            "e@x",
            List.of(
                new PublicationRefDto(
                    "isbn1",
                    "t",
                    null,
                    LocalDate.of(2024, 2, 1),
                    "BOOK",
                    ReferenceStatus.CONFIRMED)));

    String json = StandardCharsets.UTF_8.decode(values.write(author)).toString();

    assertThat(json).startsWith("{\"isni\":\"isni1\"").contains("01.02.2024");
    assertThat(values.read(values.write(author))).isEqualTo(author);
  }
}
