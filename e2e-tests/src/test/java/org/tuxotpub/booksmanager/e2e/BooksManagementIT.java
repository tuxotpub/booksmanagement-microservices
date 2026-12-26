package org.tuxotpub.booksmanager.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Tracing;
import com.microsoft.playwright.assertions.LocatorAssertions;
import com.microsoft.playwright.assertions.PlaywrightAssertions;
import com.microsoft.playwright.options.AriaRole;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Browser end-to-end tests of the whole stack: the UI, sign-in with Keycloak (its real login page;
 * the only role is librarian), both services, their databases, and the saga (publication-service →
 * author-service: outbox → Debezium → Kafka; the reply back: reply outbox → relay → Kafka). Run
 * with {@code ./mvnw -Pe2e -pl e2e-tests verify}, which starts the compose stack first. Every
 * test creates its own uniquely named data and deletes it afterwards, so the seed data stays
 * intact. A Playwright trace of each test is written to {@code target/playwright-traces} ({@code
 * npx playwright show-trace <file>} or trace.playwright.dev).
 */
@SpringBootTest(
    classes = E2eTestConfiguration.class,
    webEnvironment = SpringBootTest.WebEnvironment.NONE)
@SuppressWarnings("checkstyle:AbbreviationAsWordInName") // *IT: selected by failsafe
class BooksManagementIT {

  private static final Pattern AUTHOR_URL = Pattern.compile(".*/authors/([0-9X]{16})$");

  @Autowired private Browser browser;
  @Autowired private BooksApi api;
  @Autowired private E2eProperties properties;

  private BrowserContext context;
  private Page page;

  /** Unique per test, so names, emails and ISBNs never collide with seed data or earlier runs. */
  private final String run = UUID.randomUUID().toString().substring(0, 8);

  private final List<String> createdAuthors = new ArrayList<>();
  private final List<String> createdPublications = new ArrayList<>();

  @BeforeEach
  void openBrowserContext() {
    context =
        browser.newContext(
            new Browser.NewContextOptions().setBaseURL(properties.baseUrl().toString()));
    context.setDefaultTimeout(15_000);
    // sign-in round trips through Keycloak take a few seconds
    PlaywrightAssertions.setDefaultAssertionTimeout(15_000);
    context.tracing().start(new Tracing.StartOptions().setScreenshots(true).setSnapshots(true));
    page = context.newPage();
  }

  @AfterEach
  void closeBrowserContextAndCleanUp(TestInfo testInfo) {
    try {
      context.tracing().stop(
              new Tracing.StopOptions().setPath(
                      Path.of(
                          "target",
                          "playwright-traces",
                          testInfo.getTestMethod().orElseThrow().getName() + ".zip")));
      context.close();
    } finally {
      createdPublications.forEach(api::deletePublication);
      createdAuthors.forEach(api::deleteAuthor);
    }
  }

  @Test
  void everybodyCanBrowseButOnlySignedInUsersChange() {
    page.navigate("/authors");
    assertThat(page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Sign in")))
        .isVisible();
    assertThat(page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("name1")))
        .isVisible();
    assertThat(page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("New author")))
        .hasCount(0);
    assertThat(page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("Edit")))
        .hasCount(0);

    page.navigate("/publications");
    assertThat(page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("title1")))
        .isVisible();
    assertThat(
            page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("New publication")))
        .hasCount(0);

    // a create page sends a signed-out user to the login
    page.navigate("/publications/new");
    page.waitForURL(Pattern.compile(Pattern.quote(properties.authUrl().toString()) + "/realms/.*"));
    assertThat(page.locator("#username")).isVisible();
  }

  @Test
  void shellLoadsBothMicroFrontends() {
    signIn(properties.librarian());

    page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("Authors").setExact(true))
        .click();
    assertThat(page).hasURL(Pattern.compile(".*/authors$"));
    assertThat(page.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setName("Authors")))
        .isVisible();
    assertThat(page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("New author")))
        .isVisible();

    page.getByRole(
            AriaRole.LINK, new Page.GetByRoleOptions().setName("Publications").setExact(true))
        .click();
    assertThat(page).hasURL(Pattern.compile(".*/publications$"));
    assertThat(
            page.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setName("Publications")))
        .isVisible();
    assertThat(
            page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("New publication")))
        .isVisible();
  }

  @Test
  void librarianCreatesAnAuthor() {
    final String surname = "Form-" + run;
    final String email = "e2e-" + run + "@test.com";
    String isni = BooksApi.randomIsni();
    createdAuthors.add(isni);
    signIn(properties.librarian());

    page.navigate("/authors");
    page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("New author")).click();
    assertThat(page.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setName("New author")))
        .isVisible();

    page.getByLabel("ISNI", new Page.GetByLabelOptions().setExact(true)).fill(isni);
    page.getByLabel("Name", new Page.GetByLabelOptions().setExact(true)).fill("E2E");
    page.getByLabel("Surname", new Page.GetByLabelOptions().setExact(true)).fill(surname);
    page.getByLabel("Email", new Page.GetByLabelOptions().setExact(true)).fill(email);
    page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Save")).click();

    Assertions.assertThat(keyFromUrl(AUTHOR_URL)).isEqualTo(isni);
    assertThat(
            page.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setName("E2E " + surname)))
        .isVisible();
    assertThat(page.getByText("No publications.")).isVisible();

    BooksApi.Author stored = api.author(isni);
    Assertions.assertThat(stored.name()).isEqualTo("E2E");
    Assertions.assertThat(stored.surname()).isEqualTo(surname);
    Assertions.assertThat(stored.email()).isEqualTo(email);

    // the new author is listed: on the last page, since the list is ordered by ISNI and random ones
    // start with 9
    page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("Back to the authors"))
        .click();
    assertThat(page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("name1")))
        .isVisible();
    Locator lastPage =
        page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Last page"));
    if (lastPage.isEnabled()) {
      lastPage.click();
    }
    assertThat(page.getByRole(AriaRole.ROW).filter(new Locator.FilterOptions().setHasText(email)))
        .hasCount(1);
  }

  @Test
  void showsValidationErrorsForMissingNameAndBlankIsni() {
    signIn(properties.librarian());
    page.navigate("/authors/new");

    page.getByLabel("ISNI", new Page.GetByLabelOptions().setExact(true)).fill("   ");
    page.getByLabel("Surname", new Page.GetByLabelOptions().setExact(true)).fill("Nameless-" + run);
    page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Save")).click();

    assertThat(page.getByText("Name is required")).isVisible();
    assertThat(page.getByText("ISNI is required")).isVisible();
    assertThat(page).hasURL(Pattern.compile(".*/authors/new$"));
  }

  @Test
  void linksNewPublicationToAnAuthorAndTheSagaConfirmsTheLink() {
    BooksApi.Author author =
        api.createAuthor(BooksApi.randomIsni(), "E2E", "Saga-" + run, "saga-" + run + "@test.com");
    createdAuthors.add(author.isni());
    signIn(properties.librarian());
    final String authorName = author.name() + " " + author.surname();
    String title = "E2E book " + run;
    String isbn = "e2e-" + run;
    createdPublications.add(isbn);

    // create the publication in the UI, referencing the author
    page.navigate("/publications/new");
    page.getByLabel("Title", new Page.GetByLabelOptions().setExact(true)).fill(title);
    page.getByLabel("ISBN", new Page.GetByLabelOptions().setExact(true)).fill(isbn);
    page.getByLabel("Release date", new Page.GetByLabelOptions().setExact(true)).fill("2026-03-14");
    page.getByLabel("Type", new Page.GetByLabelOptions().setExact(true)).fill("Book");
    openSelect("Authors");
    page.getByRole(AriaRole.OPTION, new Page.GetByRoleOptions().setName(authorName).setExact(true))
        .click();
    page.keyboard().press("Escape");
    page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Save")).click();

    page.waitForURL(Pattern.compile(".*/publications/" + Pattern.quote(isbn) + "$"));
    assertThat(page.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setName(title)))
        .isVisible();
    assertThat(page.getByText("14.03.2026")).isVisible();

    // the link starts PENDING; author-service links it (Kafka) and confirms it (Kafka reply from
    // its reply outbox)
    awaitReferenceConfirmed(authorName);
    Assertions.assertThat(api.publication(isbn).authors())
        .containsExactly(
            new BooksApi.AuthorRef(
                author.isni(), author.name(), author.surname(), author.email(), "CONFIRMED"));

    // author-service stored the back reference: follow the link to the author's page (other
    // feature)
    page.locator("ul.references")
        .getByRole(AriaRole.LINK, new Locator.GetByRoleOptions().setName(authorName))
        .click();
    assertThat(page).hasURL(Pattern.compile(".*/authors/" + author.isni() + "$"));
    awaitReferenceConfirmed(title);
    Assertions.assertThat(api.author(author.isni()).publications())
        .containsExactly(
            new BooksApi.PublicationRef(isbn, title, null, "14.03.2026", "Book", "CONFIRMED"));
  }

  /**
   * Signs in through Keycloak's login page ({@code email:password}) and waits until the app shows
   * it.
   */
  private void signIn(String login) {
    String[] credentials = login.split(":", 2);
    page.navigate("/");
    page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Sign in")).click();
    page.locator("#username").fill(credentials[0]);
    page.locator("#password").fill(credentials[1]);
    page.locator("#kc-login").click();
    assertThat(page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Sign out")))
        .isVisible();
  }

  /**
   * Opens the select labelled {@code label}. Its options are loaded asynchronously, and Angular
   * Material ignores a click on a select without options, so this clicks until the panel is open.
   */
  private void openSelect(String label) {
    Locator select =
        page.getByRole(AriaRole.COMBOBOX, new Page.GetByRoleOptions().setName(label));
    await()
        .atMost(Duration.ofSeconds(15))
        .pollInSameThread()
        .untilAsserted(() -> {
          select.click();
          assertThat(select)
              .hasAttribute(
                  "aria-expanded",
                  "true",
                  new LocatorAssertions.HasAttributeOptions().setTimeout(500));
        });
  }

  /**
   * Waits until the detail page shows the reference labelled {@code label} as confirmed. The page
   * does not poll by itself, so this clicks its Refresh button (shown while a reference is pending)
   * in between. Awaitility polls in the test thread, since Playwright objects are not thread-safe.
   */
  private void awaitReferenceConfirmed(String label) {
    Locator status =
        page.locator("ul.references li")
            .filter(new Locator.FilterOptions().setHasText(label))
            .locator(".status");
    Locator refresh =
        page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Refresh"));
    await()
        .atMost(properties.sagaTimeout())
        .pollInSameThread()
        .pollInterval(Duration.ofSeconds(1))
        .untilAsserted(() -> {
          if (refresh.isVisible()) {
            refresh.click();
          }
          assertThat(status)
              .hasText("confirmed", new LocatorAssertions.HasTextOptions().setTimeout(1_000));
        });
  }

  /**
   * Waits for the detail page a form navigates to after saving and returns the key (ISNI) from its
   * URL.
   */
  private String keyFromUrl(Pattern detailUrl) {
    page.waitForURL(detailUrl);
    Matcher matcher = detailUrl.matcher(page.url());
    Assertions.assertThat(matcher.matches()).isTrue();
    return matcher.group(1);
  }
}
