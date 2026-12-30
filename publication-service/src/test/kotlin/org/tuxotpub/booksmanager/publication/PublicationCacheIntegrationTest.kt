package org.tuxotpub.booksmanager.publication

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.cache.CacheManager
import org.springframework.transaction.support.TransactionTemplate
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.PUBLICATION_CACHE
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.PublicationCatalogController
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.PublicationDto
import org.tuxotpub.booksmanager.publication.application.port.inbound.AuthorSyncUseCase
import org.tuxotpub.booksmanager.publication.application.port.inbound.PublicationCommandUseCase
import org.tuxotpub.booksmanager.publication.domain.Isbn
import org.tuxotpub.booksmanager.publication.domain.author
import org.tuxotpub.booksmanager.publication.domain.publicationOf

/** The caching annotations with an in-memory cache instead of Redis. */
@SpringBootTest(properties = ["spring.cache.type=simple"])
class PublicationCacheIntegrationTest {

    @Autowired
    private lateinit var catalog: PublicationCatalogController

    @Autowired
    private lateinit var publications: PublicationCommandUseCase

    @Autowired
    private lateinit var authorSync: AuthorSyncUseCase

    @Autowired
    private lateinit var cacheManager: CacheManager

    @Autowired
    private lateinit var transaction: TransactionTemplate

    private companion object {
        const val ISBN = "cache-it-1"
    }

    @BeforeEach
    fun createAndCacheThePublication() {
        publications.save(publicationOf(isbn = ISBN, title = "before"))
        catalog.findByIsbn(" $ISBN ")
        assertThat(cached()).isNotNull()
    }

    @AfterEach
    fun deleteThePublication() {
        publications.deleteByIsbn(Isbn(ISBN))
        assertThat(cached()).isNull()
    }

    @Test
    fun readsTheChangedPublicationAfterAnUpdate() {
        publications.update(publicationOf(isbn = ISBN, title = "after"))

        assertThat(cached()).isNull()
        assertThat(catalog.findByIsbn(ISBN).title).isEqualTo("after")
    }

    @Test
    fun evictsAfterChangesOfTheSaga() {
        authorSync.onAuthorPublicationsChanged(
            author("cache-it-isni"),
            setOf(Isbn(ISBN)),
            emptySet(),
            emptySet()
        )

        assertThat(catalog.findByIsbn(ISBN).authors).hasSize(1)
    }

    /** In code: `@Transactional` would include the set-up and the checks after the rollback. */
    @Test
    fun keepsTheEntryUntilTheCommit() {
        transaction.executeWithoutResult { status ->
            publications.update(publicationOf(isbn = ISBN, title = "rolled back"))
            assertThat(cached()).isNotNull()
            status.setRollbackOnly()
        }

        assertThat(cached()).isNotNull()
        assertThat(catalog.findByIsbn(ISBN).title).isEqualTo("before")
    }

    private fun cached(): PublicationDto? =
        cacheManager.getCache(PUBLICATION_CACHE)?.get(ISBN, PublicationDto::class.java)
}
