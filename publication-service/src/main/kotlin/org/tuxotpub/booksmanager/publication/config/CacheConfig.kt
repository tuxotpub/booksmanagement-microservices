package org.tuxotpub.booksmanager.publication.config

import org.springframework.boot.cache.autoconfigure.RedisCacheManagerBuilderCustomizer
import org.springframework.cache.annotation.CachingConfigurer
import org.springframework.cache.annotation.EnableCaching
import org.springframework.cache.interceptor.CacheErrorHandler
import org.springframework.cache.interceptor.LoggingCacheErrorHandler
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.PUBLICATION_CACHE
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.PublicationDto
import tools.jackson.databind.json.JsonMapper

/**
 * Spring Cache for the catalog's single reads: `PublicationCatalogController` fills the cache, the persistence adapter
 * evicts changed publications after the commit. `spring.cache.type` is `redis`, shared by all replicas, or `none`
 * (nothing is cached).
 */
@Configuration
@EnableCaching
class CacheConfig : CachingConfigurer {

    /**
     * The cached publications as JSON; the other settings are `spring.cache.redis.*`. In code, because no annotation or
     * property sets the format of a cache's values.
     */
    @Bean
    fun publicationCacheCustomizer(jsonMapper: JsonMapper) =
        RedisCacheManagerBuilderCustomizer { builder ->
            val json = JacksonJsonRedisSerializer(jsonMapper, PublicationDto::class.java)
            builder
                .disableCreateOnMissingCache()
                .withCacheConfiguration(
                    PUBLICATION_CACHE,
                    builder.cacheDefaults()
                        .serializeValuesWith(SerializationPair.fromSerializer(json))
                )
        }

    /**
     * Redis may be down: a failed cache access is logged (WARN) and the database answers. In code, because
     * `@EnableCaching` can't set the handler.
     */
    override fun errorHandler(): CacheErrorHandler = LoggingCacheErrorHandler()
}
