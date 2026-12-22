package org.tuxotpub.booksmanager.common.aop;

import java.util.Arrays;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Trace logging of the use-case boundary: every public method of an application service ({@code
 * org.tuxotpub.booksmanager..application.service}) is logged on entry and exit, with its duration.
 *
 * <p>Logged at DEBUG (arguments) and TRACE (results) through the <em>target class's</em> logger, so
 * it is off by default and can be switched on per service class, e.g. {@code
 * logging.level.org.tuxotpub.booksmanager=DEBUG}. When the level is off the call is not touched at
 * all (no argument formatting, no timing). Failures are logged at DEBUG without a stack trace: the
 * caller (exception handler, Kafka error handler) owns the error log, so an exception is not logged
 * twice. Registered by {@code BooksManagementAutoConfiguration}.
 */
@Aspect
public class LogAop {

  /** Matches the public methods of the application services. */
  @Pointcut("execution(public * org.tuxotpub.booksmanager..application.service..*(..))")
  public void useCaseBoundary() {}

  /** Logs arguments and duration at DEBUG and the result at TRACE. */
  @Around("useCaseBoundary()")
  public Object logAround(ProceedingJoinPoint joinPoint) throws Throwable {
    Logger log = LoggerFactory.getLogger(joinPoint.getSignature().getDeclaringType());
    if (!log.isDebugEnabled()) {
      return joinPoint.proceed();
    }
    String method = joinPoint.getSignature().getName();
    log.debug("-> {}({})", method, Arrays.toString(joinPoint.getArgs()));
    long start = System.nanoTime();
    try {
      Object result = joinPoint.proceed();
      long millis = (System.nanoTime() - start) / 1_000_000;
      if (log.isTraceEnabled()) {
        log.trace("<- {}() = {} [{} ms]", method, result, millis);
      } else {
        log.debug("<- {}() [{} ms]", method, millis);
      }
      return result;
    } catch (Throwable e) {
      log.debug(
          "<- {}() threw {}: {} [{} ms]",
          method,
          e.getClass().getSimpleName(),
          e.getMessage(),
          (System.nanoTime() - start) / 1_000_000);
      throw e;
    }
  }
}
