package org.tuxotpub.booksmanager.common.autoconfigure;

import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.observation.ObservationPredicate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.actuate.autoconfigure.endpoint.web.WebEndpointProperties;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.tuxotpub.booksmanager.common.aop.CorrelationIdAop;
import org.tuxotpub.booksmanager.common.aop.LogAop;
import org.tuxotpub.booksmanager.common.exceptions.RestResponseExceptionHandler;
import org.tuxotpub.booksmanager.common.logging.CorrelationIdFilter;
import org.tuxotpub.booksmanager.common.observability.ActuatorObservationPredicate;
import org.tuxotpub.booksmanager.common.observability.HistogramBucketsMeterFilter;

/**
 * Registers the shared beans of {@code booksmanagement-common} in every service that has it on the
 * classpath (listed in {@code
 * META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports}), so the
 * services need no component scan of this module. Each bean backs off if the service defines its
 * own. {@code ApiSecurity} and {@code KeycloakJwtAuthenticationConverter} are not beans: the
 * services use them in their own security configuration.
 */
@AutoConfiguration
public class BooksManagementAutoConfiguration {

  /** DEBUG/TRACE trace of the application services. */
  @Bean
  @ConditionalOnMissingBean
  public LogAop logAop() {
    return new LogAop();
  }

  /** Correlation id in the MDC during {@code @CorrelationId} methods (Kafka listeners, relay). */
  @Bean
  @ConditionalOnMissingBean
  public CorrelationIdAop correlationIdAop() {
    return new CorrelationIdAop();
  }

  /**
   * Shared RFC 9457 error handling, ordered after the services' own {@code *WebExceptionHandler}s.
   */
  @Bean
  @ConditionalOnMissingBean
  @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
  public RestResponseExceptionHandler restResponseExceptionHandler() {
    return new RestResponseExceptionHandler();
  }

  /**
   * Correlation id in the MDC, first in the filter chain (before Spring Security) so every log line
   * has it.
   */
  @Bean
  @ConditionalOnMissingBean(name = "correlationIdFilter")
  @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
  public FilterRegistrationBean<CorrelationIdFilter> correlationIdFilter() {
    FilterRegistrationBean<CorrelationIdFilter> registration =
        new FilterRegistrationBean<>(new CorrelationIdFilter());
    registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
    return registration;
  }

  /**
   * Buckets for every timer and summary: needed for percentiles and by Fluent Bit's OTLP input, see
   * the filter.
   */
  @Bean
  @ConditionalOnMissingBean
  @ConditionalOnClass(MeterFilter.class)
  public HistogramBucketsMeterFilter histogramBucketsMeterFilter() {
    return new HistogramBucketsMeterFilter();
  }

  /**
   * Spring Data JPA auditing: sets the {@code @CreatedDate}/{@code @LastModifiedDate} columns of
   * {@code BaseEntity}. Backs off if the service enables it itself.
   */
  @Configuration(proxyBeanMethods = false)
  @EnableJpaAuditing
  @ConditionalOnMissingBean(name = "jpaAuditingHandler")
  static class JpaAuditingConfiguration {}

  /**
   * No spans/request metrics for the actuator's requests (health checks, probes). Only with the
   * actuator on the classpath (both services); the base path is the actuator's own {@code
   * management.endpoints.web.base-path}.
   */
  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass({ObservationPredicate.class, WebEndpointProperties.class})
  @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
  static class ActuatorObservationConfiguration {

    @Bean
    @ConditionalOnMissingBean
    ActuatorObservationPredicate actuatorObservationPredicate(
        ObjectProvider<WebEndpointProperties> properties) {
      return new ActuatorObservationPredicate(
          properties.getIfAvailable(WebEndpointProperties::new).getBasePath());
    }
  }
}
