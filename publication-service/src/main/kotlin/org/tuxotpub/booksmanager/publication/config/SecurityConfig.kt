package org.tuxotpub.booksmanager.publication.config

import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.web.SecurityFilterChain
import org.springframework.web.servlet.HandlerExceptionResolver
import org.tuxotpub.booksmanager.common.security.ApiSecurity
import org.tuxotpub.booksmanager.common.security.ApiSecurity.LIBRARIAN
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.PublicationAdminApi.Companion.PATH as ADMIN

/**
 * Who may do what (Keycloak access tokens, see [ApiSecurity]): only the administration API is secured, for
 * librarians: `PublicationAdminController` ([ADMIN]) and its OpenAPI description (group `admin`, [ApiSecurity.API_DOCS]).
 * Everything else (`PublicationCatalogController`, the catalog's OpenAPI description, Swagger UI, actuator health, ...) is
 * open to everyone, signed in or not.
 */
@Configuration
class SecurityConfig {

    @Bean
    fun securityFilterChain(
        http: HttpSecurity,
        @Qualifier("handlerExceptionResolver") exceptionResolver: HandlerExceptionResolver
    ): SecurityFilterChain = ApiSecurity.apply(http, exceptionResolver)
        .authorizeHttpRequests { requests ->
            requests
                .requestMatchers(ADMIN, "$ADMIN/**").hasRole(LIBRARIAN)
                .requestMatchers(*ApiSecurity.PUBLIC_API_DOCS).permitAll()
                .requestMatchers(*ApiSecurity.API_DOCS).hasRole(LIBRARIAN)
                .anyRequest().permitAll()
        }
        .build()
}
