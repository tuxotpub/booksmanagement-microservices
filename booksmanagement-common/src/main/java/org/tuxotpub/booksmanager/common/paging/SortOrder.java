package org.tuxotpub.booksmanager.common.paging;

import java.util.Objects;

/**
 * One sort criterion of a list: a property of the listed domain objects and its direction. Which
 * properties a list can be sorted by is decided by its endpoint (the inbound adapter validates the
 * client's choice); the outbound adapter always adds the public key as the last criterion, so pages
 * neither overlap nor skip.
 *
 * @param property name of the domain property, e.g. {@code surname}
 * @param descending {@code true} for descending, {@code false} for ascending order
 */
public record SortOrder(String property, boolean descending) {

  /** Validates that the property is present and not blank. */
  public SortOrder {
    Objects.requireNonNull(property, "property");
    if (property.isBlank()) {
      throw new IllegalArgumentException("property must not be blank");
    }
  }

  /** Sorts by {@code property}, ascending. */
  public static SortOrder asc(String property) {
    return new SortOrder(property, false);
  }

  /** Sorts by {@code property}, descending. */
  public static SortOrder desc(String property) {
    return new SortOrder(property, true);
  }
}
