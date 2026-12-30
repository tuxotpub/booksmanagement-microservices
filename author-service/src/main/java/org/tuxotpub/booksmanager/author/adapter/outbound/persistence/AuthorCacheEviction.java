package org.tuxotpub.booksmanager.author.adapter.outbound.persistence;

import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Evicts a changed author from the catalog's cache once the change is committed: before that,
 * another request could cache the old state again. A bean of its own, not {@code @CacheEvict} on
 * the adapter, which runs inside the transaction. Covers the saga's changes too.
 */
@Component
class AuthorCacheEviction {

  /** Name of the web adapter's cache (adapters don't depend on each other). */
  private static final String CACHE = "authors";

  /** Runs after the commit; the annotation does the work. */
  @TransactionalEventListener
  @CacheEvict(cacheNames = CACHE, key = "#changed.isni()")
  public void onAuthorChanged(AuthorChanged changed) {
    // nothing to do but the eviction
  }
}
