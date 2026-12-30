package org.tuxotpub.booksmanager.publication.config

import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import org.springframework.data.redis.cache.RedisCacheManager
import org.springframework.data.redis.connection.RedisConnectionFactory
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.AuthorRefDto
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.PUBLICATION_CACHE
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.PublicationDto
import org.tuxotpub.booksmanager.publication.domain.ReferenceStatus
import tools.jackson.module.kotlin.jacksonMapperBuilder

class CacheConfigTest {

    @Test
    fun storesPublicationsAsJson() {
        val builder = RedisCacheManager.builder(mock<RedisConnectionFactory>())
        CacheConfig().publicationCacheCustomizer(jacksonMapperBuilder().build())
            .customize(builder)
        val values = builder.getCacheConfigurationFor(PUBLICATION_CACHE).orElseThrow()
            .valueSerializationPair
        val publication = PublicationDto(
            isbn = "isbn1",
            title = "t",
            releaseDate = LocalDate.of(2024, 2, 1),
            authors = listOf(AuthorRefDto("isni1", "n", "s", "e@x", ReferenceStatus.CONFIRMED))
        )

        val json = Charsets.UTF_8.decode(values.write(publication)).toString()

        assertThat(json).startsWith("{\"isbn\":\"isbn1\"").contains("01.02.2024")
        assertThat(values.read(values.write(publication))).isEqualTo(publication)
    }
}
