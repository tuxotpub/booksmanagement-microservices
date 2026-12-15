package org.tuxotpub.booksmanager.e2e;

import java.time.Instant;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * The tests' access to Keycloak: a client-credentials token of the test client {@code bm-e2e} (its service
 * account is a librarian; it exists in the dev realm only), used for the API set-up/clean-up calls
 * ({@link #bearerToken()}).
 */
class Keycloak {

    private final RestClient client;
    private final E2eProperties properties;
    private String token;
    private Instant expires = Instant.MIN;

    Keycloak(RestClient.Builder builder, E2eProperties properties) {
        this.client = builder.baseUrl(properties.authUrl().toString()).build();
        this.properties = properties;
    }

    /** Adds {@code Authorization: Bearer <token>} to every request of a client. */
    ClientHttpRequestInterceptor bearerToken() {
        return (request, body, execution) -> {
            request.getHeaders().setBearerAuth(token());
            return execution.execute(request, body);
        };
    }

    private synchronized String token() {
        if (Instant.now().isAfter(expires)) {
            LinkedMultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("grant_type", "client_credentials");
            form.add("client_id", properties.clientId());
            form.add("client_secret", properties.clientSecret());
            Map<?, ?> response = client.post()
                    .uri("/realms/{realm}/protocol/openid-connect/token", properties.realm())
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve().body(Map.class);
            token = (String) response.get("access_token");
            expires = Instant.now().plusSeconds(((Number) response.get("expires_in")).longValue() - 30);
        }
        return token;
    }
}
