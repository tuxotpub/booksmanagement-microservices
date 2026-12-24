package org.tuxotpub.booksmanager.publication.adapter.inbound.web

import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.equalTo
import org.hamcrest.Matchers.not
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.mockito.InjectMocks
import org.mockito.Mock
import org.mockito.junit.jupiter.MockitoExtension
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.tuxotpub.booksmanager.common.paging.PageQuery
import org.tuxotpub.booksmanager.common.paging.PageResult
import org.tuxotpub.booksmanager.common.paging.SortOrder
import org.tuxotpub.booksmanager.common.web.SortParameter
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.PublicationCatalogApi.Companion.PATH as CATALOG
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.WebTestSupport.A1
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.WebTestSupport.A2
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.WebTestSupport.publication1
import org.tuxotpub.booksmanager.publication.application.port.inbound.PublicationQueryUseCase
import org.tuxotpub.booksmanager.publication.domain.Isbn
import org.tuxotpub.booksmanager.publication.domain.Isni
import org.tuxotpub.booksmanager.publication.domain.Publication
import org.tuxotpub.booksmanager.publication.domain.PublicationNotFoundException
import org.tuxotpub.booksmanager.publication.domain.copy
import org.tuxotpub.booksmanager.publication.domain.isnis

@ExtendWith(MockitoExtension::class)
class PublicationCatalogControllerTest {

    @Mock
    private lateinit var publicationQueries: PublicationQueryUseCase

    @InjectMocks
    private lateinit var controller: PublicationCatalogController

    private lateinit var mockMvc: MockMvc

    @BeforeEach
    fun setUp() {
        mockMvc = WebTestSupport.mockMvcFor(controller)
    }

    @Test
    fun findByKey_trimsTheKey() {
        whenever(publicationQueries.findByIsbn(Isbn("ISBN-B1"))).thenReturn(publication1)
        whenever(
            publicationQueries.findByAuthorIsni(Isni(A1), PageQuery(0, 20))
        ).thenReturn(PageResult(listOf(publication1), 1))
        mockMvc.perform(get("$CATALOG/{isbn}", " ISBN-B1 ")).andExpect(status().isOk)
        mockMvc.perform(get("$CATALOG/author/{isni}", " $A1 ")).andExpect(status().isOk)
    }

    @Test
    fun findByIsbn() {
        whenever(publicationQueries.findByIsbn(Isbn("ISBN-B1"))).thenReturn(publication1)
        mockMvc.perform(get("$CATALOG/ISBN-B1").accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.isbn", equalTo("ISBN-B1")))
            .andExpect(jsonPath("$.id").doesNotExist())
            .andExpect(jsonPath("$.releaseDate", equalTo("01.07.2016")))
            .andExpect(jsonPath("$.authors[*].isni", contains(A1, A2)))
            .andExpect(jsonPath("$.authors[0].publication").doesNotExist())
    }

    @Test
    fun findByIsbn_showsReferenceStatus() {
        whenever(
            publicationQueries.findByIsbn(Isbn("ISBN-B1"))
        ).thenReturn(publication1.copy(pendingAuthorIsnis = isnis(A2)))
        mockMvc.perform(get("$CATALOG/ISBN-B1"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.authors[*].status", contains("CONFIRMED", "PENDING")))
    }

    @Test
    fun findByIsbn_notFound() {
        whenever(
            publicationQueries.findByIsbn(Isbn("isbn9"))
        ).thenThrow(PublicationNotFoundException.byIsbn(Isbn("isbn9")))
        mockMvc.perform(get("$CATALOG/isbn9"))
            .andExpect(status().isNotFound)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status", equalTo(404)))
            .andExpect(jsonPath("$.title", equalTo("Not Found")))
            .andExpect(jsonPath("$.detail", equalTo("Publication with ISBN isbn9 not found")))
            .andExpect(jsonPath("$.instance", equalTo("$CATALOG/isbn9")))
    }

    @Test
    fun unexpectedError_is500WithoutInternals() {
        whenever(
            publicationQueries.findAll(PageQuery(0, 20))
        ).thenThrow(IllegalStateException("connection to db-host:5432 refused"))
        mockMvc.perform(get(CATALOG))
            .andExpect(status().isInternalServerError)
            .andExpect(jsonPath("$.title", equalTo("Internal Server Error")))
            .andExpect(content().string(not(containsString("db-host"))))
            .andExpect(content().string(not(containsString("IllegalStateException"))))
    }

    @Test
    fun findAll() {
        whenever(
            publicationQueries.findAll(PageQuery(0, 20))
        ).thenReturn(PageResult(listOf(publication1), 1))
        mockMvc.perform(get(CATALOG))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.content[0].isbn", equalTo("ISBN-B1")))
            .andExpect(jsonPath("$.page", equalTo(0)))
            .andExpect(jsonPath("$.size", equalTo(20)))
            .andExpect(jsonPath("$.totalElements", equalTo(1)))
            .andExpect(jsonPath("$.totalPages", equalTo(1)))
    }

    @Test
    fun findAll_requestedPage() {
        whenever(
            publicationQueries.findAll(PageQuery(2, 5))
        ).thenReturn(PageResult(listOf(publication1), 11))
        mockMvc.perform(get("$CATALOG?page=2&size=5"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.page", equalTo(2)))
            .andExpect(jsonPath("$.size", equalTo(5)))
            .andExpect(jsonPath("$.totalElements", equalTo(11)))
            .andExpect(jsonPath("$.totalPages", equalTo(3)))
    }

    @ParameterizedTest
    @CsvSource(
        "title, false",
        "'title,asc', false",
        "'releaseDate,desc', true",
        "'isbn,desc', true",
        "type, false"
    )
    fun lists_sorted(sort: String, descending: Boolean) {
        val query = PageQuery(0, 20, listOf(SortOrder(sort.substringBefore(','), descending)))
        whenever(publicationQueries.findAll(query)).thenReturn(PageResult(listOf(publication1), 1))
        whenever(
            publicationQueries.findByAuthorIsni(Isni(A2), query)
        ).thenReturn(PageResult(listOf(publication1), 1))
        for (path in listOf(CATALOG, "$CATALOG/author/$A2")) {
            mockMvc.perform(get(path).param("sort", sort))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.content[0].isbn", equalTo("ISBN-B1")))
        }
    }

    @ParameterizedTest
    @CsvSource(
        "id",
        "authors",
        "description",
        "'title,up'",
        "'title,'",
        "release_date",
        "'title,desc,isbn'"
    )
    fun lists_rejectAnUnknownSort(sort: String) {
        for (path in listOf(CATALOG, "$CATALOG/author/$A2")) {
            mockMvc.perform(get(path).param("sort", sort))
                .andExpect(status().isBadRequest)
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors[*].field", contains("sort")))
                .andExpect(jsonPath("$.errors[*].message", contains(SortParameter.MESSAGE)))
        }
        verifyNoInteractions(publicationQueries)
    }

    @ParameterizedTest
    @CsvSource("page=-1,page", "page=1000001,page", "size=0,size", "size=101,size")
    fun lists_rejectPageOutOfRange(parameter: String, field: String) {
        for (path in listOf(CATALOG, "$CATALOG/author/$A2")) {
            mockMvc.perform(get("$path?$parameter"))
                .andExpect(status().isBadRequest)
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors[*].field", contains(field)))
        }
        verifyNoInteractions(publicationQueries)
    }

    @Test
    fun findAll_rejectsPageThatIsNoNumber() {
        mockMvc.perform(get("$CATALOG?page=abc"))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.detail", equalTo("Invalid value for 'page', expected int.")))
    }

    @Test
    fun findByAuthorIsni() {
        whenever(
            publicationQueries.findByAuthorIsni(Isni(A2), PageQuery(1, 10))
        ).thenReturn(PageResult(listOf(publication1), 11))
        mockMvc.perform(get("$CATALOG/author/$A2?page=1&size=10"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.content[0].isbn", equalTo("ISBN-B1")))
            .andExpect(jsonPath("$.totalPages", equalTo(2)))
    }

    @ParameterizedTest
    @CsvSource("' ', must not be blank", "LONG, size must be between 0 and 255")
    fun findByKey_rejectsBlankOrTooLongKey(key: String, message: String) {
        val value = if (key == "LONG") "x".repeat(MAX_LENGTH + 1) else key
        for ((template, field) in listOf(
            "$CATALOG/{key}" to "isbn",
            "$CATALOG/author/{key}" to "isni"
        )) {
            mockMvc.perform(get(template, value))
                .andExpect(status().isBadRequest)
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors[*].field", contains(field)))
                .andExpect(jsonPath("$.errors[*].message", contains(message)))
        }
        verifyNoInteractions(publicationQueries)
    }
}
