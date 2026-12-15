package org.tuxotpub.booksmanager.common.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.io.IOException;

/**
 * The security set-up both services share: each is a stateless OAuth2 resource server that accepts Keycloak
 * access tokens ({@code Authorization: Bearer ...}; issuer, keys and audience in {@code spring.security.oauth2.resourceserver.jwt.*}).
 * Each service's {@code config/SecurityConfig} calls {@link #apply} and adds its own authorization rules.
 * <p>
 * 401 and 403 raised by the filter chain are passed to Spring MVC's {@link HandlerExceptionResolver}, so they are
 * answered by {@code RestResponseExceptionHandler} like every other error: an RFC 9457 problem with the correlation
 * id, logged once.
 */
public final class ApiSecurity {

    /** The only realm role: may add, edit and delete authors and publications. Reading is public. */
    public static final String LIBRARIAN = "LIBRARIAN";

    /** springdoc group of the public catalog API (its OpenAPI description is public). */
    public static final String CATALOG_API_GROUP = "catalog";

    /** springdoc group of the librarians' administration API (its OpenAPI description is for librarians only). */
    public static final String ADMIN_API_GROUP = "admin";

    /** The public OpenAPI descriptions: the catalog group and Swagger UI's configuration (lists the groups). */
    public static final String[] PUBLIC_API_DOCS = {
            "/v3/api-docs/swagger-config", "/v3/api-docs/" + CATALOG_API_GROUP, "/v3/api-docs.yaml/" + CATALOG_API_GROUP
    };

    /** Every other OpenAPI description (the admin group, the ungrouped one): librarians only. */
    public static final String[] API_DOCS = {"/v3/api-docs", "/v3/api-docs/**", "/v3/api-docs.yaml", "/v3/api-docs.yaml/**"};

    private ApiSecurity() {
    }

    /**
     * Stateless bearer-token resource server: no session, no CSRF (no cookies are used), JWTs converted by
     * {@link KeycloakJwtAuthenticationConverter}, errors as problems. Authorization rules are left to the caller.
     */
    public static HttpSecurity apply(HttpSecurity http, HandlerExceptionResolver exceptionResolver) throws Exception {
        AuthenticationEntryPoint entryPoint = (request, response, e) ->
                resolve(exceptionResolver, request, response, e, HttpStatus.UNAUTHORIZED);
        AccessDeniedHandler accessDeniedHandler = (request, response, e) ->
                resolve(exceptionResolver, request, response, e, HttpStatus.FORBIDDEN);
        return http
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable)
                // the H2 console (default profile) renders in frames of its own origin
                .headers(headers -> headers.frameOptions(frame -> frame.sameOrigin()))
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(new KeycloakJwtAuthenticationConverter()))
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler));
    }

    private static void resolve(HandlerExceptionResolver exceptionResolver, HttpServletRequest request,
            HttpServletResponse response, Exception e, HttpStatus fallback) throws IOException {
        if (exceptionResolver.resolveException(request, response, null, e) == null) {
            response.sendError(fallback.value());
        }
    }
}
