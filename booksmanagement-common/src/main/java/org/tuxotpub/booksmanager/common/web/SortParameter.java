package org.tuxotpub.booksmanager.common.web;

import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.tuxotpub.booksmanager.common.paging.SortOrder;

/**
 * The {@code sort} request parameter of the list endpoints: {@code <property>} or {@code
 * <property>,asc|desc} (default ascending), e.g. {@code sort=surname,desc}. Each endpoint validates
 * it against its own sortable properties with {@code @Pattern(regexp = "(a|b)" +
 * SortParameter.DIRECTION, message = SortParameter.MESSAGE)} (400 with {@code errors}), so {@link
 * #parse(String)} only sees valid values. Without it, lists are ordered by the public key.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class SortParameter {

  /**
   * Optional direction suffix of the {@code @Pattern} regular expression, after the property
   * alternatives.
   */
  public static final String DIRECTION = "(,(asc|desc))?";

  /**
   * Message of the {@code @Pattern} constraint (the regular expression itself is no help to a
   * client).
   */
  public static final String MESSAGE =
      "must be a sortable property, optionally followed by ,asc or ,desc";

  /** The sort criteria of {@code value}: none when it is absent or blank. */
  public static List<SortOrder> parse(String value) {
    if (value == null || value.isBlank()) {
      return List.of();
    }
    String[] parts = value.trim().split(",", 2);
    String property = parts[0].trim();
    boolean descending = parts.length > 1 && parts[1].trim().equalsIgnoreCase("desc");
    return List.of(new SortOrder(property, descending));
  }
}
