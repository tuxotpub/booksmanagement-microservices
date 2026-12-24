package org.tuxotpub.booksmanager.common.aop;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.MDC;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.expression.Expression;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.tuxotpub.booksmanager.common.logging.CorrelationId;
import org.tuxotpub.booksmanager.common.logging.CorrelationIdFilter;

/**
 * Sets the MDC's correlation id for the duration of every {@link CorrelationId} method and removes
 * it afterwards, also if the method throws. Registered by {@code BooksManagementAutoConfiguration}.
 */
@Aspect
public class CorrelationIdAop {

  private final ExpressionParser parser = new SpelExpressionParser();
  private final ParameterNameDiscoverer parameterNames = new DefaultParameterNameDiscoverer();
  private final Map<String, Expression> expressions = new ConcurrentHashMap<>();

  /** Runs the method with the correlation id its annotation describes. */
  @Around("@annotation(correlationId)")
  public Object withCorrelationId(ProceedingJoinPoint joinPoint, CorrelationId correlationId)
      throws Throwable {
    MDC.put(CorrelationIdFilter.MDC_KEY, evaluate(correlationId.value(), joinPoint));
    try {
      return joinPoint.proceed();
    } finally {
      MDC.remove(CorrelationIdFilter.MDC_KEY);
    }
  }

  private String evaluate(String expression, ProceedingJoinPoint joinPoint) {
    Method method = ((MethodSignature) joinPoint.getSignature()).getMethod();
    return expressions
        .computeIfAbsent(expression, parser::parseExpression)
        .getValue(
            new MethodBasedEvaluationContext(
                joinPoint.getTarget(), method, joinPoint.getArgs(), parameterNames),
            String.class);
  }
}
