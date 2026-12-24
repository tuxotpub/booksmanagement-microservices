package org.tuxotpub.booksmanager.common.logging;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Puts a correlation id into the logging MDC ({@link CorrelationIdFilter#MDC_KEY}) while the
 * annotated method runs, so all its log lines can be found together. For work that no HTTP request
 * starts (Kafka records, outbox rows); requests get theirs from {@link CorrelationIdFilter}.
 *
 * <p>Applied by {@code CorrelationIdAop} through a Spring proxy: it has no effect on calls within
 * the same class or on objects that are not Spring beans.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface CorrelationId {

  /**
   * The id as a SpEL expression over the method's parameters, e.g. {@code "'outbox-' + #row.id"}.
   */
  String value();
}
