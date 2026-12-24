package org.tuxotpub.booksmanager.author.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.tuxotpub.booksmanager.author.adapter.inbound.web.AuthorDto.MAX_LENGTH;
import static org.tuxotpub.booksmanager.author.adapter.inbound.web.WebTestSupport.AUTHOR_1;
import static org.tuxotpub.booksmanager.author.adapter.inbound.web.WebTestSupport.ISNI;
import static org.tuxotpub.booksmanager.author.adapter.inbound.web.WebTestSupport.PUBLICATION_1;
import static org.tuxotpub.booksmanager.author.adapter.inbound.web.WebTestSupport.PUBLICATION_3;
import static org.tuxotpub.booksmanager.author.adapter.inbound.web.WebTestSupport.REQUIRED;
import static org.tuxotpub.booksmanager.author.domain.TestPublications.publication;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.tuxotpub.booksmanager.author.application.port.inbound.AuthorCommandUseCase;
import org.tuxotpub.booksmanager.author.domain.Author;
import org.tuxotpub.booksmanager.author.domain.AuthorAlreadyExistsException;
import org.tuxotpub.booksmanager.author.domain.Isni;

@ExtendWith(MockitoExtension.class)
class AuthorAdminControllerTest {

  @Mock private AuthorCommandUseCase authorCommands;

  /** The real (generated) mapper: the tests cover the DTO <-> domain mapping too. */
  @Spy private AuthorDtoMapper mapper = new AuthorDtoMapperImpl();

  @InjectMocks private AuthorAdminController controller;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = WebTestSupport.mockMvcFor(controller);
  }

  private static Author author1WithIsbn1() {
    return Author.builder()
        .isni(new Isni(ISNI))
        .name("Name1")
        .surname("LName1")
        .email("lname1@test.com")
        .publications(Set.of(publication("isbn1", "Title1").pending()))
        .build();
  }

  @Test
  void save_mapsDtoToDomainAndBack() throws Exception {
    when(authorCommands.save(any())).thenReturn(AUTHOR_1);

    mockMvc
        .perform(
            post(AuthorAdminApi.PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"isni":"%s","name":"Name1","surname":"LName1","email":"lname1@test.com",
                     "publications":[{"isbn":"isbn3","title":" Title3 "},
                                     {"isbn":"isbn1","title":"Title1","description":"Description1",
                                      "releaseDate":"01.07.2016","type":"book"}]}
                    """
                        .formatted(ISNI)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.isni", equalTo(ISNI)))
        .andExpect(jsonPath("$.id").doesNotExist())
        .andExpect(jsonPath("$.publications[*].isbn", contains("isbn1", "isbn3")))
        .andExpect(jsonPath("$.publications[0].title", equalTo("Title1")))
        .andExpect(jsonPath("$.publications[0].description", equalTo("Description1")))
        .andExpect(jsonPath("$.publications[0].releaseDate", equalTo("01.07.2016")))
        .andExpect(jsonPath("$.publications[0].type", equalTo("book")))
        .andExpect(jsonPath("$.publications[0].id").doesNotExist());

    ArgumentCaptor<Author> captor = ArgumentCaptor.forClass(Author.class);
    verify(authorCommands).save(captor.capture());
    assertThat(captor.getValue())
        .usingRecursiveComparison()
        .isEqualTo(
            Author.builder()
                .isni(new Isni(ISNI))
                .name("Name1")
                .surname("LName1")
                .email("lname1@test.com")
                .publications(Set.of(PUBLICATION_3.pending(), PUBLICATION_1.pending()))
                .build());
    // order kept, text trimmed
    assertThat(captor.getValue().publications()).containsExactly(PUBLICATION_3, PUBLICATION_1);
  }

  @Test
  void saveAndUpdate_duplicateIsbnsAreRejected() throws Exception {
    // the same ISBN once trimmed, although the details differ
    String body =
        """
        {"isni":"%s",%s,"publications":[{"isbn":"isbn1","title":"Title1"},
                                        {"isbn":" isbn1 ","title":"Other"}]}
        """
            .formatted(ISNI, REQUIRED);
    for (var request : List.of(post(AuthorAdminApi.PATH), put(AuthorAdminApi.PATH))) {
      mockMvc
          .perform(request.contentType(MediaType.APPLICATION_JSON).content(body))
          .andExpect(status().isBadRequest())
          .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
          .andExpect(jsonPath("$.errors[*].field", contains("publications")))
          .andExpect(
              jsonPath("$.detail", equalTo("publications: must not contain the same ISBN twice")));
    }
    verifyNoInteractions(authorCommands);
  }

  @Test
  void save_missingIsbnsAreNotDuplicates() throws Exception {
    mockMvc
        .perform(
            post(AuthorAdminApi.PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"isni":"%s",%s,"publications":[{"isbn":" ","title":"a"},{"isbn":" ","title":"b"},
                                                    {"title":"c"},{"title":"d"}]}
                    """
                        .formatted(ISNI, REQUIRED)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors.length()", equalTo(4)))
        .andExpect(jsonPath("$.errors[*].message", everyItem(equalTo("must not be blank"))));
    verifyNoInteractions(authorCommands);
  }

  @Test
  void save_publicationWithoutTitleIsRejected() throws Exception {
    mockMvc
        .perform(
            post(AuthorAdminApi.PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"isni\":\"%s\",%s,\"publications\":[{\"isbn\":\"isbn1\"}]}"
                        .formatted(ISNI, REQUIRED)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[*].field", contains("publications[0].title")))
        .andExpect(jsonPath("$.errors[0].message", equalTo("must not be blank")));
    verifyNoInteractions(authorCommands);
  }

  @Test
  void save_missingOrEmptyPublicationsAreAccepted() throws Exception {
    when(authorCommands.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    for (String publications : List.of("null", "[]")) {
      mockMvc
          .perform(
              post(AuthorAdminApi.PATH)
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      "{\"isni\":\"%s\",%s,\"publications\":%s}"
                          .formatted(ISNI, REQUIRED, publications)))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.isni", equalTo(ISNI)))
          .andExpect(jsonPath("$.publications.length()", equalTo(0)));
    }
  }

  @Test
  void save_nullIsbnIsRejected() throws Exception {
    mockMvc
        .perform(
            post(AuthorAdminApi.PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"isni\":\"%s\",%s,\"publications\":[{\"isbn\":null,\"title\":\"Title1\"}]}"
                        .formatted(ISNI, REQUIRED)))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.errors[0].field", equalTo("publications[0].isbn")))
        .andExpect(jsonPath("$.errors[0].message", equalTo("must not be blank")))
        .andExpect(jsonPath("$.detail", equalTo("publications[0].isbn: must not be blank")));
    verifyNoInteractions(authorCommands);
  }

  @Test
  void save_blankIsbnIsRejected() throws Exception {
    mockMvc
        .perform(
            post(AuthorAdminApi.PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"isni\":\"%s\",%s,\"publications\":[{\"isbn\":\"  \",\"title\":\"Title1\"}]}"
                        .formatted(ISNI, REQUIRED)))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.errors[0].field", equalTo("publications[0].isbn")))
        .andExpect(jsonPath("$.errors[0].message", equalTo("must not be blank")))
        .andExpect(jsonPath("$.detail", equalTo("publications[0].isbn: must not be blank")));
    verifyNoInteractions(authorCommands);
  }

  @Test
  void save_blankFieldsAreRejected() throws Exception {
    mockMvc
        .perform(
            post(AuthorAdminApi.PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"isni\":\""
                        + " \",\"name\":\"\",\"surname\":null,\"publications\":[{\"isbn\":\"isbn1\",\"title\":\"Title1\"}]}"))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(
            jsonPath("$.errors[*].field", containsInAnyOrder("isni", "name", "surname", "email")))
        .andExpect(jsonPath("$.errors[*].message", everyItem(equalTo("must not be blank"))));
    verifyNoInteractions(authorCommands);
  }

  @Test
  void save_tooLongFieldsAreRejected() throws Exception {
    String tooLong = "x".repeat(MAX_LENGTH + 1);
    mockMvc
        .perform(
            post(AuthorAdminApi.PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"isni":"%1$s","name":"%1$s","surname":"%1$s","email":"%1$s",
                     "publications":[{"isbn":"%1$s","title":"%1$s","description":"%1$s","type":"%1$s"}]}\
                    """
                        .formatted(tooLong)))
        .andExpect(status().isBadRequest())
        .andExpect(
            jsonPath(
                "$.errors[*].field",
                containsInAnyOrder(
                    "isni",
                    "name",
                    "surname",
                    "email",
                    "publications[0].isbn",
                    "publications[0].title",
                    "publications[0].description",
                    "publications[0].type")))
        .andExpect(
            jsonPath(
                "$.errors[?(@.field == 'name')].message",
                contains("size must be between 0 and 255")))
        .andExpect(
            jsonPath(
                "$.errors[*].field",
                not(containsString(tooLong)))); // rejected values are never echoed
    verifyNoInteractions(authorCommands);
  }

  @Test
  void save_fieldsUpToTheMaximumLengthAreAccepted() throws Exception {
    when(authorCommands.save(any())).thenReturn(AUTHOR_1);
    String max = "x".repeat(MAX_LENGTH);
    mockMvc
        .perform(
            post(AuthorAdminApi.PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"isni\":\"%1$s\",\"name\":\"%1$s\",\"surname\":\"%1$s\",\"email\":\"%1$s\",\"publications\":[{\"isbn\":\"%1$s\",\"title\":\"%1$s\",\"description\":\"%1$s\",\"type\":\"%1$s\"}]}"
                        .formatted(max)))
        .andExpect(status().isOk());
  }

  @Test
  void save_isniInUse_isConflict() throws Exception {
    when(authorCommands.save(any())).thenThrow(new AuthorAlreadyExistsException(new Isni(ISNI)));
    mockMvc
        .perform(
            post(AuthorAdminApi.PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"isni\":\"%s\",%s,\"publications\":[{\"isbn\":\"isbn1\",\"title\":\"Title1\"}]}"
                        .formatted(ISNI, REQUIRED)))
        .andExpect(status().isConflict())
        .andExpect(
            jsonPath("$.detail", equalTo("An author with ISNI " + ISNI + " already exists.")));
  }

  @Test
  void integrityViolation_is409WithoutSql() throws Exception {
    when(authorCommands.save(any()))
        .thenThrow(
            new DataIntegrityViolationException(
                "Unique index or primary key violation: BM.AUTHOR(UNIQUE_COL)"));
    mockMvc
        .perform(
            post(AuthorAdminApi.PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"isni\":\"%s\",%s,\"publications\":[{\"isbn\":\"isbn1\",\"title\":\"Title1\"}]}"
                        .formatted(ISNI, REQUIRED)))
        .andExpect(status().isConflict())
        .andExpect(content().string(not(containsString("BM.AUTHOR"))));
  }

  @Test
  void update() throws Exception {
    when(authorCommands.update(any())).thenReturn(AUTHOR_1);
    mockMvc
        .perform(
            put(AuthorAdminApi.PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"isni\":\"%s\",%s,\"publications\":[{\"isbn\":\"isbn1\",\"title\":\"Title1\"}]}"
                        .formatted(ISNI, REQUIRED)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name", equalTo("Name1")));

    ArgumentCaptor<Author> captor = ArgumentCaptor.forClass(Author.class);
    verify(authorCommands).update(captor.capture());
    assertThat(captor.getValue())
        .usingRecursiveComparison()
        .isEqualTo(author1WithIsbn1());
  }

  @Test
  void update_blankFieldsAreRejected() throws Exception {
    mockMvc
        .perform(
            put(AuthorAdminApi.PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"isni\":\"%s\",\"name\":\"Name1\",\"surname\":\"LName1\",\"email\":\"  \",\"publications\":[{\"isbn\":\"isbn1\",\"title\":\"Title1\"}]}"
                        .formatted(ISNI)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[*].field", contains("email")));
    verifyNoInteractions(authorCommands);
  }

  @Test
  void update_ignoresReferenceStatusOnInput() throws Exception {
    when(authorCommands.update(any())).thenReturn(AUTHOR_1);
    mockMvc
        .perform(
            put(AuthorAdminApi.PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"isni\":\"%s\",%s,\"publications\":[{\"isbn\":\"isbn1\",\"title\":\"Title1\",\"status\":\"PENDING\"}]}"
                        .formatted(ISNI, REQUIRED)))
        .andExpect(status().isOk());

    ArgumentCaptor<Author> captor = ArgumentCaptor.forClass(Author.class);
    verify(authorCommands).update(captor.capture());
    assertThat(captor.getValue())
        .usingRecursiveComparison()
        .isEqualTo(author1WithIsbn1());
  }

  @Test
  void deleteByIsni() throws Exception {
    mockMvc.perform(delete(AuthorAdminApi.PATH + "/" + ISNI)).andExpect(status().isOk());
    verify(authorCommands).deleteByIsni(new Isni(ISNI));
  }

  @Test
  void deleteByIsni_trimsTheKey() throws Exception {
    mockMvc
        .perform(delete(AuthorAdminApi.PATH + "/{isni}", " " + ISNI + " "))
        .andExpect(status().isOk());
    verify(authorCommands).deleteByIsni(new Isni(ISNI));
  }

  @ParameterizedTest
  @CsvSource({"' ', must not be blank", "LONG, size must be between 0 and 255"})
  void deleteByIsni_rejectsBlankOrTooLongIsni(String key, String message) throws Exception {
    String value = key.equals("LONG") ? "x".repeat(MAX_LENGTH + 1) : key;
    mockMvc
        .perform(delete(AuthorAdminApi.PATH + "/{key}", value))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.errors[*].field", contains("isni")))
        .andExpect(jsonPath("$.errors[*].message", contains(message)));
    verifyNoInteractions(authorCommands);
  }
}
