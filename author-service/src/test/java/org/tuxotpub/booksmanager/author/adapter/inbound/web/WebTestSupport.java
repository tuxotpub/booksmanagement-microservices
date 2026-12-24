package org.tuxotpub.booksmanager.author.adapter.inbound.web;

import static org.tuxotpub.booksmanager.author.domain.TestPublications.publication;

import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.tuxotpub.booksmanager.author.domain.Author;
import org.tuxotpub.booksmanager.author.domain.Isni;
import org.tuxotpub.booksmanager.author.domain.PublicationReference;
import org.tuxotpub.booksmanager.common.exceptions.RestResponseExceptionHandler;

/** Shared fixtures of the controller tests (standalone MockMvc, use case mocked). */
final class WebTestSupport {

  static final String ISNI = "0000000121000016";

  /** The required author fields other than the ISNI, for request bodies. */
  static final String REQUIRED =
      "\"name\":\"Name1\",\"surname\":\"LName1\",\"email\":\"lname1@test.com\"";

  static final PublicationReference PUBLICATION_1 =
      publication("isbn1", "Title1", "Description1", LocalDate.of(2016, 7, 1), "book");

  static final PublicationReference PUBLICATION_3 = publication("isbn3", "Title3");

  static final Author AUTHOR_1 =
      Author.builder()
          .id(1L)
          .isni(new Isni(ISNI))
          .name("Name1")
          .surname("LName1")
          .email("lname1@test.com")
          .publications(new LinkedHashSet<>(List.of(PUBLICATION_1, PUBLICATION_3)))
          .build();

  private WebTestSupport() {}

  /** {@code controller} with both exception handlers, as in the application. */
  static MockMvc mockMvcFor(Object controller) {
    return MockMvcBuilders.standaloneSetup(controller)
        .setControllerAdvice(new AuthorWebExceptionHandler(), new RestResponseExceptionHandler())
        .build();
  }
}
