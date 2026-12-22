package org.tuxotpub.booksmanager.common.paging;

import java.util.List;

/**
 * Which part of a list to return: the {@code page}-th page (from 0) of {@code size} items, in the
 * order of {@code sort}. Used by the services' application ports, so this package imports nothing
 * but the JDK (no Spring Data types in the application layer).
 *
 * @param page number of the page, from 0
 * @param size number of items per page, positive
 * @param sort sort criteria, most significant first; empty = by the public key. The public key
 *     always decides last.
 */
public record PageQuery(int page, int size, List<SortOrder> sort) {

  /** Validates the page and size and copies the sort criteria. */
  public PageQuery {
    if (page < 0) {
      throw new IllegalArgumentException("page must not be negative: " + page);
    }
    if (size <= 0) {
      throw new IllegalArgumentException("size must be positive: " + size);
    }
    sort = List.copyOf(sort);
  }

  /** A page in the default order (by the public key). */
  public PageQuery(int page, int size) {
    this(page, size, List.of());
  }
}
