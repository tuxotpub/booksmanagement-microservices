package org.tuxotpub.booksmanager.author.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/**
 * Bearer tokens and assertion helpers for the {@code *ControllerTestIT} classes, which call a running server through
 * {@code RestTestClient}. Keycloak isn't there, so the tests {@code @Import} {@link Config}: its {@link JwtDecoder}
 * decodes {@link #LIBRARIAN} and {@link #READER} into Keycloak-like tokens; any other token is invalid. Boot's own
 * decoders ({@code JwtDecoderConfiguration}, {@code @ConditionalOnMissingBean}) then back off. The real
 * {@code KeycloakJwtAuthenticationConverter} turns the tokens into authorities.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class TestTokens {

    /** Has the realm role {@code librarian}. */
    static final String LIBRARIAN = "librarian-token";

    /** A valid token without a realm role: signed in, but no librarian. */
    static final String READER = "reader-token";

    /** Keycloak's part in the tests: the only {@link JwtDecoder} of the context. */
    @TestConfiguration(proxyBeanMethods = false)
    static class Config {

        @Bean
        JwtDecoder testJwtDecoder() {
            return TestTokens::decode;
        }
    }

    static Jwt decode(String token) {
        Jwt.Builder jwt = Jwt.withTokenValue(token).header("alg", "none");
        return switch (token) {
            case LIBRARIAN -> jwt.subject("librarian").claim("preferred_username", "librarian@bm.local")
                    .claim("realm_access", Map.of("roles", List.of("librarian"))).build();
            case READER -> jwt.subject("reader").build();
            default -> throw new BadJwtException("Malformed token");
        };
    }

    /** Sets {@code Authorization: Bearer <token>}. */
    static Consumer<HttpHeaders> bearer(String token) {
        return headers -> headers.setBearerAuth(token);
    }

    /** A JSON path result that is exactly these values, in this order. */
    static Consumer<List<Object>> containsExactly(Object... expected) {
        return actual -> assertThat(actual).containsExactly(expected);
    }

    /** A JSON path result that is not empty and has only this value. */
    static Consumer<List<Object>> allEqualTo(Object expected) {
        return actual -> assertThat(actual).isNotEmpty().containsOnly(expected);
    }

    /** A JSON path number of at least {@code min}. */
    static Consumer<Integer> atLeast(int min) {
        return actual -> assertThat(actual).isGreaterThanOrEqualTo(min);
    }
}
