package org.tuxotpub.booksmanager.e2e;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the end-to-end tests, overridable like any Spring Boot property
 * ({@code -De2e.headless=false}, {@code E2E_BASE_URL=...}).
 *
 * @param baseUrl     origin of the UI (default: the SPA, on the gateway's origin; the micro-frontends are served
 *                    outside the gateway, {@code http://localhost:4300})
 * @param apiUrl      base URL of the APIs (Traefik, which routes {@code /api/authors|books} and
 *                    {@code /api/admin/authors|books})
 * @param browser     {@code chromium}, {@code firefox} or {@code webkit}
 * @param headless    false to watch the browser
 * @param slowMo      delay in ms between Playwright actions (handy with {@code headless=false})
 * @param sagaTimeout how long the saga (Kafka + gRPC) may take to confirm a new reference
 * @param authUrl     Keycloak as the browser reaches it
 * @param realm       the application's realm
 * @param clientId    confidential test client (dev realm only) whose service account is a librarian: API set-up and
 *                    clean-up
 * @param clientSecret its secret
 * @param librarian   demo librarian login ({@code email:password})
 */
@ConfigurationProperties("e2e")
public record E2eProperties(
        @DefaultValue("http://localhost:4200") URI baseUrl,
        @DefaultValue("http://localhost:4200/api") URI apiUrl,
        @DefaultValue("chromium") String browser,
        @DefaultValue("true") boolean headless,
        @DefaultValue("0") double slowMo,
        @DefaultValue("30s") Duration sagaTimeout,
        @DefaultValue("http://localhost:8180") URI authUrl,
        @DefaultValue("booksmanagement") String realm,
        @DefaultValue("bm-e2e") String clientId,
        @DefaultValue("bm-e2e-dev-secret") String clientSecret,
        @DefaultValue("librarian@bm.local:librarian") String librarian) {
}
