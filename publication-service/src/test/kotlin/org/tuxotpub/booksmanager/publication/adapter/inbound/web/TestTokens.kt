package org.tuxotpub.booksmanager.publication.adapter.inbound.web

import java.util.function.Consumer
import org.assertj.core.api.Assertions.assertThat
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.http.HttpHeaders
import org.springframework.security.oauth2.jwt.BadJwtException
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.test.web.servlet.client.RestTestClient

/**
 * Bearer tokens and assertion helpers for the `*ControllerTestIT` classes, which call a running server through
 * [RestTestClient]. Keycloak isn't there, so the tests `@Import` [Config]: its [JwtDecoder] decodes [LIBRARIAN] and
 * [READER] into Keycloak-like tokens; any other token is invalid. Boot's own decoders (`JwtDecoderConfiguration`,
 * `@ConditionalOnMissingBean`) then back off. The real `KeycloakJwtAuthenticationConverter` turns the tokens into
 * authorities.
 */
internal object TestTokens {

    /** Has the realm role `librarian`. */
    const val LIBRARIAN = "librarian-token"

    /** A valid token without a realm role: signed in, but no librarian. */
    const val READER = "reader-token"

    /** Keycloak's part in the tests: the only [JwtDecoder] of the context. */
    @TestConfiguration(proxyBeanMethods = false)
    class Config {

        @Bean
        fun testJwtDecoder(): JwtDecoder = JwtDecoder(::decode)
    }

    fun decode(token: String): Jwt {
        val jwt = Jwt.withTokenValue(token).header("alg", "none")
        return when (token) {
            LIBRARIAN -> jwt.subject("librarian").claim("preferred_username", "librarian@bm.local")
                .claim("realm_access", mapOf("roles" to listOf("librarian"))).build()

            READER -> jwt.subject("reader").build()

            else -> throw BadJwtException("Malformed token")
        }
    }

    /** Sets `Authorization: Bearer <token>`. */
    fun bearer(token: String): Consumer<HttpHeaders> = Consumer { it.setBearerAuth(token) }

    /** A JSON path result that is exactly these values, in this order. */
    fun containsExactly(vararg expected: Any): Consumer<List<Any>> =
        Consumer { assertThat(it).containsExactly(*expected) }

    /** A JSON path result that is not empty and has only this value. */
    fun allEqualTo(expected: Any): Consumer<List<Any>> =
        Consumer { assertThat(it).isNotEmpty().containsOnly(expected) }

    /** A JSON path number of at least [min]. */
    fun atLeast(min: Int): Consumer<Int> = Consumer { assertThat(it).isGreaterThanOrEqualTo(min) }

    /** The response body (as text) does not contain any of [texts]. */
    fun RestTestClient.ResponseSpec.assertBodyLacks(vararg texts: String) {
        expectBody().consumeWith {
            assertThat(String(it.responseBody!!, Charsets.UTF_8)).doesNotContain(*texts)
        }
    }
}
