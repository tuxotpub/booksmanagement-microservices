package org.tuxotpub.booksmanager.publication

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.PublicationCatalogController
import org.tuxotpub.booksmanager.publication.application.port.inbound.PublicationCommandUseCase
import org.tuxotpub.booksmanager.publication.domain.Isbn
import org.tuxotpub.booksmanager.publication.domain.publicationOf

/** The cache is on, but Redis is down (nothing listens on port 1): the service works without it. */
@SpringBootTest(properties = ["spring.cache.type=redis", "spring.data.redis.port=1"])
class PublicationCacheWithoutRedisTest {

    @Autowired
    private lateinit var catalog: PublicationCatalogController

    @Autowired
    private lateinit var publications: PublicationCommandUseCase

    @Test
    fun readsAndWritesWithoutRedis() {
        publications.save(publicationOf(isbn = "cache-down-1", title = "t"))

        assertThat(catalog.findByIsbn("cache-down-1").title).isEqualTo("t")
        publications.deleteByIsbn(Isbn("cache-down-1"))
    }
}
