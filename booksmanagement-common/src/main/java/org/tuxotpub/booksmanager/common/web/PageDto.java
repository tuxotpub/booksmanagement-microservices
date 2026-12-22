package org.tuxotpub.booksmanager.common.web;

import java.util.List;
import java.util.function.Function;
import org.tuxotpub.booksmanager.common.paging.PageQuery;
import org.tuxotpub.booksmanager.common.paging.PageResult;

/**
 * Response body of every endpoint that returns a list: one page of it. Also holds the limits of the
 * {@code page} and {@code size} request parameters, so all services page alike.
 *
 * @param content the items of the page, empty when it is beyond the end
 * @param page number of the page, from 0
 * @param size requested page size
 * @param totalElements number of items on all pages
 * @param totalPages number of pages
 */
public record PageDto<T>(List<T> content, int page, int size, long totalElements, long totalPages) {

  /** Page size when the client gives none. */
  public static final int DEFAULT_SIZE = 20;

  /** Largest page size a client may ask for. */
  public static final int MAX_SIZE = 100;

  /**
   * Last page a client may ask for: keeps the row offset (page * size) within an {@code int}, as
   * Hibernate needs.
   */
  public static final int MAX_PAGE = 1_000_000;

  /** Creates a page; the number of pages follows from {@code totalElements} and {@code size}. */
  public static <T> PageDto<T> of(List<T> content, int page, int size, long totalElements) {
    return new PageDto<>(content, page, size, totalElements, (totalElements + size - 1) / size);
  }

  /**
   * The page {@code query} asked for, with the items of {@code result} converted by {@code toDto}.
   */
  public static <T, R> PageDto<R> of(
      PageResult<T> result, PageQuery query, Function<? super T, ? extends R> toDto) {
    List<R> content = result.content().stream().<R>map(toDto).toList();
    return of(content, query.page(), query.size(), result.totalElements());
  }
}
