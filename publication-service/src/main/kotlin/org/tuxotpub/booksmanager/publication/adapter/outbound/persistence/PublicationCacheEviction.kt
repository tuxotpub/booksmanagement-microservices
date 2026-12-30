package org.tuxotpub.booksmanager.publication.adapter.outbound.persistence

import org.springframework.cache.annotation.CacheEvict
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionalEventListener

/** Name of the web adapter's cache (adapters don't depend on each other). */
private const val CACHE = "publications"

/** The publication with this ISBN was written or deleted; only for [PublicationCacheEviction]. */
data class PublicationChanged(val isbn: String)

/**
 * Evicts a changed publication from the catalog's cache once the change is committed: before that, another request
 * could cache the old state again. A bean of its own, not `@CacheEvict` on the adapter, which runs inside the
 * transaction. Covers the saga's changes too.
 */
@Component
class PublicationCacheEviction {

    /** Runs after the commit; the annotation does the work. */
    @TransactionalEventListener
    @CacheEvict(cacheNames = [CACHE], key = "#changed.isbn")
    fun onPublicationChanged(changed: PublicationChanged) {
        // nothing to do but the eviction
    }
}
