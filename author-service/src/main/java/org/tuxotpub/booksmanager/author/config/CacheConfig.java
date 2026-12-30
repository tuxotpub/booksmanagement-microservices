package org.tuxotpub.booksmanager.author.config;

import org.springframework.boot.cache.autoconfigure.RedisCacheManagerBuilderCustomizer;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.cache.interceptor.LoggingCacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import org.tuxotpub.booksmanager.author.adapter.inbound.web.AuthorCatalogController;
import org.tuxotpub.booksmanager.author.adapter.inbound.web.AuthorDto;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spring Cache for the catalog's single reads: {@link AuthorCatalogController} fills the cache, the
 * persistence adapter evicts changed authors after the commit. {@code spring.cache.type} is {@code
 * redis}, shared by all replicas, or {@code none} (nothing is cached).
 */
@Configuration
@EnableCaching
public class CacheConfig implements CachingConfigurer {

  /**
   * The cached authors as JSON; the other settings are {@code spring.cache.redis.*}. In code,
   * because no annotation or property sets the format of a cache's values.
   */
  @Bean
  public RedisCacheManagerBuilderCustomizer authorCacheCustomizer(JsonMapper jsonMapper) {
    return builder ->
        builder
            .disableCreateOnMissingCache()
            .withCacheConfiguration(
                AuthorCatalogController.CACHE,
                builder
                    .cacheDefaults()
                    .serializeValuesWith(
                        SerializationPair.fromSerializer(
                            new JacksonJsonRedisSerializer<>(jsonMapper, AuthorDto.class))));
  }

  /**
   * Redis may be down: a failed cache access is logged (WARN) and the database answers.
   * In code, because {@code @EnableCaching} can't set the handler.
   */
  @Override
  public CacheErrorHandler errorHandler() {
    return new LoggingCacheErrorHandler();
  }
}
