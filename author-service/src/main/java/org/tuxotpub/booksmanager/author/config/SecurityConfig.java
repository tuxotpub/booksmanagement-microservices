package org.tuxotpub.booksmanager.author.config;

import static org.tuxotpub.booksmanager.common.security.ApiSecurity.LIBRARIAN;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.tuxotpub.booksmanager.author.adapter.inbound.web.AuthorAdminApi;
import org.tuxotpub.booksmanager.common.security.ApiSecurity;

/**
 * Who may do what (Keycloak access tokens, see {@link ApiSecurity}): only the administration API is
 * secured, for librarians: {@code AuthorAdminController} ({@link AuthorAdminApi#PATH}) and its
 * OpenAPI description (group {@code admin}, {@link ApiSecurity#API_DOCS}). Everything else ({@code
 * AuthorCatalogController}, the catalog's OpenAPI description, Swagger UI, actuator health, ...) is
 * open to everyone, signed in or not.
 */
@Configuration
public class SecurityConfig {

  /** The shared API security plus this service's URL rules. */
  @Bean
  public SecurityFilterChain securityFilterChain(
      HttpSecurity http,
      @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver)
      throws Exception {
    return ApiSecurity.apply(http, exceptionResolver)
        .authorizeHttpRequests(requests ->
            requests
                .requestMatchers(AuthorAdminApi.PATH, AuthorAdminApi.PATH + "/**")
                .hasRole(LIBRARIAN)
                .requestMatchers(ApiSecurity.PUBLIC_API_DOCS)
                .permitAll()
                .requestMatchers(ApiSecurity.API_DOCS)
                .hasRole(LIBRARIAN)
                .anyRequest()
                .permitAll())
        .build();
  }
}
