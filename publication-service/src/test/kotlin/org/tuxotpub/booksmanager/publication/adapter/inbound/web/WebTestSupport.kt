package org.tuxotpub.booksmanager.publication.adapter.inbound.web

import java.time.LocalDate
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.tuxotpub.booksmanager.common.exceptions.RestResponseExceptionHandler
import org.tuxotpub.booksmanager.publication.domain.authorOf
import org.tuxotpub.booksmanager.publication.domain.publicationOf

/** Shared fixtures of the controller tests (standalone MockMvc, use case mocked). */
internal object WebTestSupport {

    const val A1 = "0000000121000016"
    const val A2 = "0000000121000024"

    val author1 = authorOf(A1, "Name1", "Surname1", "name1@test.com")
    val author2 = authorOf(A2, "Name2", "Surname2", "name2@test.com")

    /** [isni] with the details N, S, e@test.com, as JSON. */
    fun authorRef(isni: String) =
        """{"isni":"$isni","name":"N","surname":"S","email":"e@test.com"}"""

    /** What [authorRef] maps to. */
    fun refAuthor(isni: String) = authorOf(isni, "N", "S", "e@test.com")

    val publication1 = publicationOf(
        id = 1,
        isbn = "ISBN-B1",
        title = "Title1",
        description = "Desc1",
        releaseDate = LocalDate.of(2016, 7, 1),
        authors = linkedSetOf(author1, author2)
    )

    val librarian = JwtAuthenticationToken(
        Jwt.withTokenValue("t").header("alg", "none").subject("librarian").build(),
        listOf(SimpleGrantedAuthority("ROLE_LIBRARIAN"))
    )

    /** [controller] with both exception handlers, as in the application. */
    fun mockMvcFor(controller: Any): MockMvc = MockMvcBuilders.standaloneSetup(controller)
        .setControllerAdvice(
            PublicationWebExceptionHandler(),
            RestResponseExceptionHandler()
        ).build()
}
