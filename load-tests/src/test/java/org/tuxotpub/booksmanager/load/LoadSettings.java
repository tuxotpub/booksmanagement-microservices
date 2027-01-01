package org.tuxotpub.booksmanager.load;

/** Target, load and limits of the simulations, from system properties ({@code -Dload.…}). */
final class LoadSettings {

  /** The APIs at the gateway: by default of compose (kind: {@code http://localhost:14200/api}). */
  static final String API_URL = System.getProperty("load.api-url", "http://localhost:4200/api");

  /** New users per second on the first level, and how many more on each further one. */
  static final double USERS_PER_SECOND = number("load.users-per-second", 10);

  static final int LEVELS = number("load.levels", 5);
  static final int LEVEL_SECONDS = number("load.level-seconds", 30);

  /** The run fails if the 95th percentile of the response times is higher. */
  static final double MAX_P95_MILLIS = number("load.max-p95-ms", 500);

  /** The run fails if at least this share of the requests fails. */
  static final double MAX_FAILED_PERCENT = number("load.max-failed-percent", 1);

  private LoadSettings() {}

  private static int number(String name, int defaultValue) {
    String value = System.getProperty(name);
    if (value == null) {
      return defaultValue;
    }
    try {
      int number = Integer.parseInt(value);
      if (number > 0) {
        return number;
      }
    } catch (NumberFormatException e) {
      // rejected below, like a number that is too small
    }
    throw new IllegalArgumentException(
        name + " must be a whole number above 0, not '" + value + "'");
  }
}
