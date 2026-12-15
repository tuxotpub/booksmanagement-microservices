package org.tuxotpub.booksmanager.common.security;

import org.jspecify.annotations.NonNull;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns a Keycloak access token into an authentication: the realm roles ({@code realm_access.roles}) become
 * {@code ROLE_<ROLE>} authorities (upper case, e.g. {@code librarian} → {@code ROLE_LIBRARIAN}, see
 * {@link ApiSecurity#LIBRARIAN}); the name is {@code preferred_username} (falls back to {@code sub}).
 * Scopes are not mapped: the API authorizes by role only.
 */
public class KeycloakJwtAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    static final String REALM_ACCESS = "realm_access";
    static final String ROLES = "roles";
    static final String PREFERRED_USERNAME = "preferred_username";

    @Override
    public AbstractAuthenticationToken convert(@NonNull Jwt jwt) {
        String name = jwt.hasClaim(PREFERRED_USERNAME) ? jwt.getClaimAsString(PREFERRED_USERNAME) : jwt.getSubject();
        return new JwtAuthenticationToken(jwt, authorities(jwt), name);
    }

    static Collection<GrantedAuthority> authorities(Jwt jwt) {
        if (!(jwt.getClaims().get(REALM_ACCESS) instanceof Map<?, ?> realmAccess)
                || !(realmAccess.get(ROLES) instanceof Collection<?> roles)) {
            return List.of();
        }
        return roles.stream()
                .filter(String.class::isInstance)
                .map(role -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + ((String) role).toUpperCase(Locale.ROOT)))
                .toList();
    }
}
