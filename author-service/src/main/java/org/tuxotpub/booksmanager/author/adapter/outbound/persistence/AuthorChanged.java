package org.tuxotpub.booksmanager.author.adapter.outbound.persistence;

/** The author with this ISNI was written or deleted; only for {@link AuthorCacheEviction}. */
record AuthorChanged(String isni) {}
