package org.tuxotpub.booksmanager.load;

import static io.gatling.javaapi.core.CoreDsl.exec;
import static io.gatling.javaapi.core.CoreDsl.exitHereIfFailed;
import static io.gatling.javaapi.core.CoreDsl.incrementUsersPerSec;
import static io.gatling.javaapi.core.CoreDsl.jsonPath;
import static io.gatling.javaapi.core.CoreDsl.pause;
import static io.gatling.javaapi.core.CoreDsl.scenario;
import static io.gatling.javaapi.core.CoreDsl.slo;
import static io.gatling.javaapi.http.HttpDsl.http;
import static io.gatling.javaapi.http.HttpDsl.status;

import io.gatling.javaapi.core.ChainBuilder;
import io.gatling.javaapi.core.ScenarioBuilder;
import io.gatling.javaapi.core.Simulation;
import io.gatling.javaapi.http.HttpProtocolBuilder;
import java.time.Duration;

/**
 * Anonymous visitors browse the catalog: a page of authors, one of them, a page of publications,
 * one of them. The number of new visitors per second rises level by level, whether or not the
 * services keep up, to find out what fills up first.
 */
public class CatalogReadSimulation extends Simulation {

  private static final Duration THINK_TIME = Duration.ofSeconds(1);

  private final HttpProtocolBuilder protocol =
      http.baseUrl(LoadSettings.API_URL).acceptHeader("application/json");

  private final ChainBuilder browseAuthors = exec(
      http("List authors").get("/authors").queryParam("sort", "surname")
          .check(status().shouldBe(200))
          .check(jsonPath("$.content[*].isni").findRandom().saveAs("isni")),
      exitHereIfFailed(),
      pause(THINK_TIME),
      http("Get author").get("/authors/#{isni}").check(status().shouldBe(200)));

  private final ChainBuilder browsePublications = exec(
      http("List publications").get("/books").queryParam("sort", "title")
          .check(status().shouldBe(200))
          .check(jsonPath("$.content[*].isbn").findRandom().saveAs("isbn")),
      exitHereIfFailed(),
      pause(THINK_TIME),
      http("Get publication").get("/books/#{isbn}").check(status().shouldBe(200)));

  private final ScenarioBuilder visitors =
      scenario("Catalog visitors").exec(browseAuthors, pause(THINK_TIME), browsePublications);

  /** Sets up the load and the limits that decide whether the run passes. */
  public CatalogReadSimulation() {
    setUp(
        visitors.injectOpen(
            incrementUsersPerSec(LoadSettings.USERS_PER_SECOND)
                .times(LoadSettings.LEVELS)
                .eachLevelLasting(Duration.ofSeconds(LoadSettings.LEVEL_SECONDS))
                .startingFrom(LoadSettings.USERS_PER_SECOND)))
        .protocols(protocol)
        .slos(
            slo.requests().errorRatio().lt(LoadSettings.MAX_FAILED_PERCENT),
            slo.requests().responseTime().percentile(95.0).lte(LoadSettings.MAX_P95_MILLIS));
  }
}
