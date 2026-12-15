package org.tuxotpub.booksmanager.common.autoconfigure;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.tuxotpub.booksmanager.common.aop.LogAop;
import org.tuxotpub.booksmanager.common.exceptions.RestResponseExceptionHandler;
import org.tuxotpub.booksmanager.common.logging.CorrelationIdFilter;

/**
 * Registers the shared beans of {@code booksmanagement-common} in every service that has it on the classpath
 * (listed in {@code META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports}), so the
 * services need no component scan of this module. Each bean backs off if the service defines its own.
 * {@code ApiSecurity} and {@code KeycloakJwtAuthenticationConverter} are not beans: the services use them in their
 * own security configuration.
 */
@AutoConfiguration
public class BooksManagementAutoConfiguration {

    /** DEBUG/TRACE trace of the application services. */
    @Bean
    @ConditionalOnMissingBean
    public LogAop logAop() {
        return new LogAop();
    }

    /** Shared RFC 9457 error handling, ordered after the services' own {@code *WebExceptionHandler}s. */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    public RestResponseExceptionHandler restResponseExceptionHandler() {
        return new RestResponseExceptionHandler();
    }

    /** Correlation id in the MDC, first in the filter chain (before Spring Security) so every log line has it. */
    @Bean
    @ConditionalOnMissingBean(name = "correlationIdFilter")
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    public FilterRegistrationBean<CorrelationIdFilter> correlationIdFilter() {
        FilterRegistrationBean<CorrelationIdFilter> registration = new FilterRegistrationBean<>(new CorrelationIdFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }
}
