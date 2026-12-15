package org.tuxotpub.booksmanager.author.adapter.inbound.web;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.tuxotpub.booksmanager.author.adapter.inbound.web.AuthorDto.MAX_LENGTH;
import static org.tuxotpub.booksmanager.author.adapter.inbound.web.WebTestSupport.AUTHOR_1;
import static org.tuxotpub.booksmanager.author.adapter.inbound.web.WebTestSupport.ISNI;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.tuxotpub.booksmanager.author.application.port.inbound.AuthorQueryUseCase;
import org.tuxotpub.booksmanager.author.domain.AuthorNotFoundException;
import org.tuxotpub.booksmanager.common.paging.PageQuery;
import org.tuxotpub.booksmanager.common.paging.PageResult;
import org.tuxotpub.booksmanager.common.paging.SortOrder;
import org.tuxotpub.booksmanager.common.web.SortParameter;

@ExtendWith(MockitoExtension.class)
class AuthorCatalogControllerTest {

    @Mock
    private AuthorQueryUseCase authorQueries;

    /** The real (generated) mapper: the tests cover the DTO <-> domain mapping too. */
    @Spy
    private AuthorDtoMapper mapper = new AuthorDtoMapperImpl();

    @InjectMocks
    private AuthorCatalogController controller;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = WebTestSupport.mockMvcFor(controller);
    }

    @Test
    void findByKey_trimsTheKey() throws Exception {
        when(authorQueries.findByIsni(ISNI)).thenReturn(AUTHOR_1);
        when(authorQueries.findByEmail("lname1@test.com")).thenReturn(AUTHOR_1);
        mockMvc.perform(get(AuthorCatalogApi.PATH + "/{isni}", " " + ISNI + " ")).andExpect(status().isOk());
        mockMvc.perform(get(AuthorCatalogApi.PATH + "/email/{email}", " lname1@test.com ")).andExpect(status().isOk());
    }

    @Test
    void findByIsni() throws Exception {
        when(authorQueries.findByIsni(ISNI)).thenReturn(AUTHOR_1);
        mockMvc.perform(get(AuthorCatalogApi.PATH + "/" + ISNI).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isni", equalTo(ISNI)))
                .andExpect(jsonPath("$.id").doesNotExist())
                .andExpect(jsonPath("$.email", equalTo("lname1@test.com")))
                .andExpect(jsonPath("$.publications[*].isbn", contains("isbn1", "isbn3")))
                .andExpect(jsonPath("$.publications[0].author").doesNotExist())
                .andExpect(jsonPath("$.createdOn").doesNotExist());
    }

    @Test
    void findByIsni_showsReferenceStatus() throws Exception {
        when(authorQueries.findByIsni(ISNI)).thenReturn(AUTHOR_1.withPendingPublicationIsbns(Set.of("isbn3")));
        mockMvc.perform(get(AuthorCatalogApi.PATH + "/" + ISNI))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publications[*].status", contains("CONFIRMED", "PENDING")));
    }

    @Test
    void findByEmail() throws Exception {
        when(authorQueries.findByEmail("lname1@test.com")).thenReturn(AUTHOR_1);
        mockMvc.perform(get(AuthorCatalogApi.PATH + "/email/lname1@test.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isni", equalTo(ISNI)));
    }

    @Test
    void findByIsni_notFound() throws Exception {
        when(authorQueries.findByIsni("0000000121000999")).thenThrow(AuthorNotFoundException.byIsni("0000000121000999"));
        mockMvc.perform(get(AuthorCatalogApi.PATH + "/0000000121000999"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status", equalTo(404)))
                .andExpect(jsonPath("$.title", equalTo("Not Found")))
                .andExpect(jsonPath("$.detail", equalTo("Author with ISNI 0000000121000999 not found")))
                .andExpect(jsonPath("$.instance", equalTo(AuthorCatalogApi.PATH + "/0000000121000999")));
    }

    @Test
    void findAll() throws Exception {
        when(authorQueries.findAll(new PageQuery(0, 20))).thenReturn(new PageResult<>(List.of(AUTHOR_1), 1));
        mockMvc.perform(get(AuthorCatalogApi.PATH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].isni", equalTo(ISNI)))
                .andExpect(jsonPath("$.page", equalTo(0)))
                .andExpect(jsonPath("$.size", equalTo(20)))
                .andExpect(jsonPath("$.totalElements", equalTo(1)))
                .andExpect(jsonPath("$.totalPages", equalTo(1)));
    }

    @Test
    void findAll_requestedPage() throws Exception {
        when(authorQueries.findAll(new PageQuery(2, 5))).thenReturn(new PageResult<>(List.of(AUTHOR_1), 11));
        mockMvc.perform(get(AuthorCatalogApi.PATH + "?page=2&size=5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page", equalTo(2)))
                .andExpect(jsonPath("$.size", equalTo(5)))
                .andExpect(jsonPath("$.totalElements", equalTo(11)))
                .andExpect(jsonPath("$.totalPages", equalTo(3)));
    }

    @ParameterizedTest
    @CsvSource({"surname, false", "'surname,asc', false", "'email,desc', true", "'isni,desc', true", "name, false"})
    void findAll_sorted(String sort, boolean descending) throws Exception {
        String property = sort.split(",")[0];
        when(authorQueries.findAll(new PageQuery(0, 20, List.of(new SortOrder(property, descending)))))
                .thenReturn(new PageResult<>(List.of(AUTHOR_1), 1));
        mockMvc.perform(get(AuthorCatalogApi.PATH).param("sort", sort))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].isni", equalTo(ISNI)));
    }

    @ParameterizedTest
    @CsvSource({"id", "publications", "'surname,up'", "'surname,'", "Surname", "'surname,desc,isni'"})
    void findAll_rejectsAnUnknownSort(String sort) throws Exception {
        mockMvc.perform(get(AuthorCatalogApi.PATH).param("sort", sort))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors[*].field", contains("sort")))
                .andExpect(jsonPath("$.errors[*].message", contains(SortParameter.MESSAGE)));
        verifyNoInteractions(authorQueries);
    }

    @ParameterizedTest
    @CsvSource({"page=-1,page", "page=1000001,page", "size=0,size", "size=101,size"})
    void lists_rejectAPageOutOfRange(String parameter, String field) throws Exception {
        mockMvc.perform(get(AuthorCatalogApi.PATH + "?" + parameter))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors[*].field", contains(field)));
        verifyNoInteractions(authorQueries);
    }

    @Test
    void findAll_rejectsAPageThatIsNoNumber() throws Exception {
        mockMvc.perform(get(AuthorCatalogApi.PATH + "?page=abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", equalTo("Invalid value for 'page', expected int.")));
    }

    @Test
    void unexpectedError_is500WithoutInternals() throws Exception {
        when(authorQueries.findAll(new PageQuery(0, 20))).thenThrow(new IllegalStateException("connection to db-host:5432 refused"));
        mockMvc.perform(get(AuthorCatalogApi.PATH))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.title", equalTo("Internal Server Error")))
                .andExpect(content().string(not(containsString("db-host"))))
                .andExpect(content().string(not(containsString("IllegalStateException"))));
    }

    @ParameterizedTest
    @CsvSource({"' ', must not be blank", "LONG, size must be between 0 and 255"})
    void findByKey_rejectsABlankOrTooLongKey(String key, String message) throws Exception {
        String value = key.equals("LONG") ? "x".repeat(MAX_LENGTH + 1) : key;
        for (Map.Entry<String, String> templateAndField
                : Map.of(AuthorCatalogApi.PATH + "/{key}", "isni", AuthorCatalogApi.PATH + "/email/{key}", "email").entrySet()) {
            mockMvc.perform(get(templateAndField.getKey(), value))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.errors[*].field", contains(templateAndField.getValue())))
                    .andExpect(jsonPath("$.errors[*].message", contains(message)));
        }
        verifyNoInteractions(authorQueries);
    }
}
