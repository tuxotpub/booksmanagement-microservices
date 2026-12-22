package org.tuxotpub.booksmanager.common.paging;

import java.util.List;

/**
 * One page of a list, as the services' application ports return it.
 *
 * @param content the items of the page, empty when the page is beyond the end
 * @param totalElements number of items on all pages
 */
public record PageResult<T>(List<T> content, long totalElements) {

  /** Copies the content, so the result is immutable. */
  public PageResult {
    content = List.copyOf(content);
  }
}
