package org.tuxotpub.booksmanager.publication.adapter.inbound.web

import org.assertj.core.api.Assertions.assertThat
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.containsInAnyOrder
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.equalTo
import org.hamcrest.Matchers.everyItem
import org.hamcrest.Matchers.not
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.mockito.InjectMocks
import org.mockito.Mock
import org.mockito.junit.jupiter.MockitoExtension
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.PublicationAdminApi.Companion.PATH as ADMIN
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.WebTestSupport.A1
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.WebTestSupport.A2
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.WebTestSupport.authorRef
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.WebTestSupport.librarian
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.WebTestSupport.publication1
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.WebTestSupport.refAuthor
import org.tuxotpub.booksmanager.publication.application.port.inbound.PublicationCommandUseCase
import org.tuxotpub.booksmanager.publication.domain.Isbn
import org.tuxotpub.booksmanager.publication.domain.Publication
import org.tuxotpub.booksmanager.publication.domain.PublicationAlreadyExistsException
import org.tuxotpub.booksmanager.publication.domain.copy
import org.tuxotpub.booksmanager.publication.domain.isnis
import org.tuxotpub.booksmanager.publication.domain.publicationOf

@ExtendWith(MockitoExtension::class)
class PublicationAdminControllerTest {

    @Mock
    private lateinit var publicationCommands: PublicationCommandUseCase

    @InjectMocks
    private lateinit var controller: PublicationAdminController

    private lateinit var mockMvc: MockMvc

    @BeforeEach
    fun setUp() {
        mockMvc = WebTestSupport.mockMvcFor(controller)
    }

    @Test
    fun save_mapsDtoToDomainAndBack() {
        whenever(publicationCommands.save(any())).thenReturn(publication1)

        mockMvc.perform(
            post(ADMIN).principal(librarian).contentType(MediaType.APPLICATION_JSON).content(
                """
                {"isbn":"ISBN-B1","title":"Title1","description":"Desc1","releaseDate":"01.07.2016",
                 "authors":[{"isni":"$A1","name":" Name1 ","surname":"Surname1","email":"name1@test.com"},
                            {"isni":"$A2","name":"Name2","surname":"Surname2","email":"name2@test.com"}]}
                """
            )
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.isbn", equalTo("ISBN-B1")))
            .andExpect(jsonPath("$.id").doesNotExist())
            .andExpect(jsonPath("$.releaseDate", equalTo("01.07.2016")))
            .andExpect(jsonPath("$.authors[*].isni", contains(A1, A2)))
            .andExpect(jsonPath("$.authors[*].name", contains("Name1", "Name2")))
            .andExpect(jsonPath("$.authors[0].surname", equalTo("Surname1")))
            .andExpect(jsonPath("$.authors[0].email", equalTo("name1@test.com")))
            .andExpect(jsonPath("$.authors[0].id").doesNotExist())

        val captor = argumentCaptor<Publication>()
        verify(publicationCommands).save(captor.capture())
        // order kept, text trimmed
        assertThat(
            captor.firstValue
        ).usingRecursiveComparison().isEqualTo(
            publication1.copy(id = null, pendingAuthorIsnis = isnis(A1, A2))
        )
    }

    @Test
    fun saveAndUpdate_duplicateIsnisAreRejected() {
        // the same ISNI once trimmed, although the details differ
        val body =
            """
            {"isbn":"x","title":"t",
             "authors":[{"isni":"$A1","name":"N","surname":"S","email":"e@test.com"},
                        {"isni":" $A1 ","name":"Other","surname":"S","email":"e@test.com"}]}
            """
        for (request in listOf(post(ADMIN), put(ADMIN))) {
            mockMvc.perform(
                request.principal(librarian).contentType(MediaType.APPLICATION_JSON).content(body)
            )
                .andExpect(status().isBadRequest)
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors[*].field", contains("authors")))
                .andExpect(
                    jsonPath("$.detail", equalTo("authors: must not contain the same ISNI twice"))
                )
        }
        verifyNoInteractions(publicationCommands)
    }

    @Test
    fun save_missingIsnisAreNotDuplicates() {
        val details = """"name":"N","surname":"S","email":"e@test.com""""
        mockMvc.perform(
            post(ADMIN).principal(librarian).contentType(MediaType.APPLICATION_JSON).content(
                """
                {"isbn":"x","title":"t",
                 "authors":[{"isni":" ",$details},{"isni":" ",$details},{$details},{$details}]}
                """
            )
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors.length()", equalTo(4)))
            .andExpect(jsonPath("$.errors[*].message", everyItem(equalTo("must not be blank"))))
        verifyNoInteractions(publicationCommands)
    }

    @Test
    fun save_authorWithoutDetailsIsRejected() {
        mockMvc.perform(
            post(ADMIN).principal(librarian).contentType(MediaType.APPLICATION_JSON)
                .content("""{"isbn":"x","title":"t","authors":[{"isni":"$A1","name":" "}]}""")
        )
            .andExpect(status().isBadRequest)
            .andExpect(
                jsonPath(
                    "$.errors[*].field",
                    containsInAnyOrder("authors[0].name", "authors[0].surname", "authors[0].email")
                )
            )
            .andExpect(jsonPath("$.errors[*].message", everyItem(equalTo("must not be blank"))))
        verifyNoInteractions(publicationCommands)
    }

    @Test
    fun save_missingOrEmptyAuthorsAreAccepted() {
        whenever(publicationCommands.save(any())).thenAnswer { it.getArgument<Publication>(0) }
        for (authors in listOf("null", "[]")) {
            mockMvc.perform(
                post(ADMIN).principal(librarian).contentType(MediaType.APPLICATION_JSON)
                    .content("""{"isbn":"x","title":"t","authors":$authors}""")
            )
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.isbn", equalTo("x")))
                .andExpect(jsonPath("$.authors.length()", equalTo(0)))
        }
    }

    @Test
    fun save_nullIsniIsRejected() {
        mockMvc.perform(
            post(ADMIN).principal(librarian).contentType(MediaType.APPLICATION_JSON)
                .content(
                    """{"isbn":"x","title":"t","authors":[{"isni":null,"name":"N","surname":"S","email":"e@test.com"}]}"""
                )
        )
            .andExpect(status().isBadRequest)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.errors[0].field", equalTo("authors[0].isni")))
            .andExpect(jsonPath("$.errors[0].message", equalTo("must not be blank")))
            .andExpect(jsonPath("$.detail", equalTo("authors[0].isni: must not be blank")))
        verifyNoInteractions(publicationCommands)
    }

    @Test
    fun save_blankIsniIsRejected() {
        mockMvc.perform(
            post(ADMIN).principal(librarian).contentType(MediaType.APPLICATION_JSON)
                .content(
                    """{"isbn":"x","title":"t","authors":[{"isni":"  ","name":"N","surname":"S","email":"e@test.com"}]}"""
                )
        )
            .andExpect(status().isBadRequest)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.errors[0].field", equalTo("authors[0].isni")))
            .andExpect(jsonPath("$.errors[0].message", equalTo("must not be blank")))
            .andExpect(jsonPath("$.detail", equalTo("authors[0].isni: must not be blank")))
        verifyNoInteractions(publicationCommands)
    }

    @Test
    fun update() {
        whenever(publicationCommands.update(any())).thenReturn(publication1)
        mockMvc.perform(
            put(ADMIN).principal(librarian).contentType(MediaType.APPLICATION_JSON)
                .content("""{"isbn":"ISBN-B1","title":"t","authors":[${authorRef(A1)}]}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.isbn", equalTo("ISBN-B1")))

        val captor = argumentCaptor<Publication>()
        verify(publicationCommands).update(captor.capture())
        assertThat(
            captor.firstValue
        ).usingRecursiveComparison().isEqualTo(
            publicationOf(
                isbn = "ISBN-B1",
                title = "t",
                authors = setOf(refAuthor(A1)),
                pendingAuthorIsnis = isnis(A1)
            )
        )
    }

    @Test
    fun update_ignoresReferenceStatusOnInput() {
        whenever(publicationCommands.update(any())).thenReturn(publication1)
        mockMvc.perform(
            put(ADMIN).principal(librarian).contentType(MediaType.APPLICATION_JSON)
                .content(
                    """{"isbn":"i","title":"t","authors":[{"isni":"$A1","name":"N","surname":"S","email":"e@test.com","status":"PENDING"}]}"""
                )
        ).andExpect(status().isOk)

        val captor = argumentCaptor<Publication>()
        verify(publicationCommands).update(captor.capture())
        assertThat(
            captor.firstValue
        ).usingRecursiveComparison().isEqualTo(
            publicationOf(
                isbn = "i",
                title = "t",
                authors = setOf(refAuthor(A1)),
                pendingAuthorIsnis = isnis(A1)
            )
        )
    }

    @Test
    fun save_blankRequiredFieldsAreRejected() {
        mockMvc.perform(
            post(
                ADMIN
            ).principal(
                librarian
            ).contentType(
                MediaType.APPLICATION_JSON
            ).content("""{"isbn":" ","title":"","authors":[${authorRef("a1")}]}""")
        )
            .andExpect(status().isBadRequest)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.errors[*].field", containsInAnyOrder("isbn", "title")))
            .andExpect(jsonPath("$.errors[*].message", everyItem(equalTo("must not be blank"))))
        verifyNoInteractions(publicationCommands)
    }

    @Test
    fun save_tooLongFieldsAreRejected() {
        val long = "x".repeat(MAX_LENGTH + 1)
        mockMvc.perform(
            post(ADMIN).principal(librarian).contentType(MediaType.APPLICATION_JSON).content(
                """{"isbn":"$long","title":"$long","description":"$long","type":"$long",
                   "authors":[{"isni":"$long","name":"$long","surname":"$long","email":"$long"}]}"""
            )
        )
            .andExpect(status().isBadRequest)
            .andExpect(
                jsonPath(
                    "$.errors[*].field",
                    containsInAnyOrder(
                        "isbn",
                        "title",
                        "description",
                        "type",
                        "authors[0].isni",
                        "authors[0].name",
                        "authors[0].surname",
                        "authors[0].email"
                    )
                )
            )
            .andExpect(
                jsonPath(
                    "$.errors[?(@.field == 'title')].message",
                    contains("size must be between 0 and 255")
                )
            )
            // rejected values are never echoed
            .andExpect(jsonPath("$.errors[*].field", not(containsString(long))))
        verifyNoInteractions(publicationCommands)
    }

    @Test
    fun save_fieldsUpToTheMaximumLengthAreAccepted() {
        whenever(publicationCommands.save(any())).thenReturn(publication1)
        val max = "x".repeat(MAX_LENGTH)
        mockMvc.perform(
            post(ADMIN).principal(librarian).contentType(MediaType.APPLICATION_JSON).content(
                """{"isbn":"$max","title":"$max","description":"$max","type":"$max","authors":[{"isni":"$max","name":"$max","surname":"$max","email":"$max"}]}"""
            )
        ).andExpect(status().isOk)
    }

    @Test
    fun save_isbnInUse_isConflict() {
        whenever(
            publicationCommands.save(any())
        ).thenThrow(PublicationAlreadyExistsException(Isbn("isbn1")))
        mockMvc.perform(
            post(
                ADMIN
            ).principal(
                librarian
            ).contentType(
                MediaType.APPLICATION_JSON
            ).content("""{"isbn":"isbn1","title":"t","authors":[${authorRef("a1")}]}""")
        )
            .andExpect(status().isConflict)
            .andExpect(
                jsonPath("$.detail", equalTo("A publication with ISBN isbn1 already exists."))
            )
    }

    @Test
    fun integrityViolation_is409WithoutSql() {
        whenever(publicationCommands.save(any()))
            .thenThrow(
                DataIntegrityViolationException(
                    "Unique index or primary key violation: BM.PUBLICATION(UNIQUE_COL)"
                )
            )
        mockMvc.perform(
            post(
                ADMIN
            ).principal(
                librarian
            ).contentType(
                MediaType.APPLICATION_JSON
            ).content("""{"isbn":"x","title":"t","authors":[${authorRef("a1")}]}""")
        )
            .andExpect(status().isConflict)
            .andExpect(content().string(not(containsString("BM.PUBLICATION"))))
    }

    @Test
    fun deleteByIsbn() {
        mockMvc.perform(delete("$ADMIN/ISBN-B1")).andExpect(status().isOk)
        verify(publicationCommands).deleteByIsbn(Isbn("ISBN-B1"))
    }

    @Test
    fun deleteByIsbn_trimsTheKey() {
        mockMvc.perform(delete("$ADMIN/{isbn}", " ISBN-B1 ")).andExpect(status().isOk)
        verify(publicationCommands).deleteByIsbn(Isbn("ISBN-B1"))
    }

    @Test
    fun update_byLibrarian() {
        whenever(publicationCommands.update(any())).thenReturn(publication1)
        mockMvc.perform(
            put(
                ADMIN
            ).principal(
                librarian
            ).contentType(
                MediaType.APPLICATION_JSON
            ).content("""{"isbn":"ISBN-B1","title":"t","authors":[${authorRef("a1")}]}""")
        )
            .andExpect(status().isOk)
        verify(publicationCommands).update(any())
    }

    @ParameterizedTest
    @CsvSource("' ', must not be blank", "LONG, size must be between 0 and 255")
    fun deleteByIsbn_rejectsBlankOrTooLongIsbn(key: String, message: String) {
        val value = if (key == "LONG") "x".repeat(MAX_LENGTH + 1) else key
        for ((template, field) in listOf("$ADMIN/{key}" to "isbn")) {
            mockMvc.perform(delete(template, value))
                .andExpect(status().isBadRequest)
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors[*].field", contains(field)))
                .andExpect(jsonPath("$.errors[*].message", contains(message)))
        }
        verifyNoInteractions(publicationCommands)
    }
}
