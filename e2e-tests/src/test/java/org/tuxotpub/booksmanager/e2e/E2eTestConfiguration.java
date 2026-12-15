package org.tuxotpub.booksmanager.e2e;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;

import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.web.client.RestClient;

/**
 * Spring context of the end-to-end tests: no application of its own, just the test infrastructure. Playwright
 * and the browser are context singletons (started once, closed with the context); each test opens its own
 * {@link com.microsoft.playwright.BrowserContext}. Playwright downloads the browser on first use.
 */
@SpringBootConfiguration
@EnableAutoConfiguration
@EnableConfigurationProperties(E2eProperties.class)
class E2eTestConfiguration {

    @Bean(destroyMethod = "close")
    Playwright playwright() {
        return Playwright.create();
    }

    @Bean(destroyMethod = "close")
    Browser browser(Playwright playwright, E2eProperties properties) {
        BrowserType type = switch (properties.browser()) {
            case "firefox" -> playwright.firefox();
            case "webkit" -> playwright.webkit();
            default -> playwright.chromium();
        };
        return type.launch(new BrowserType.LaunchOptions()
                .setHeadless(properties.headless())
                .setSlowMo(properties.slowMo()));
    }

    @Bean
    Keycloak keycloak(RestClient.Builder builder, E2eProperties properties) {
        return new Keycloak(builder.clone(), properties);
    }

    /** The APIs, called as a librarian (client-credentials token of the test client). */
    @Bean
    BooksApi booksApi(RestClient.Builder builder, E2eProperties properties, Keycloak keycloak) {
        return new BooksApi(builder.clone()
                .baseUrl(properties.apiUrl().toString())
                .requestInterceptor(keycloak.bearerToken())
                .build());
    }
}
