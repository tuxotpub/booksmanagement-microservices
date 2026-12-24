package org.tuxotpub.booksmanager.common.logging;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Puts a correlation id into the logging MDC ({@value #MDC_KEY}) for the whole request, so every
 * log line of one request can be found together. Taken from the {@value #HEADER} request header if
 * it is a safe token (letters, digits, {@code . _ -}, at most 64 chars: no log injection),
 * otherwise generated; echoed in the response header. The console pattern shows it via {@code
 * logging.pattern.correlation}; structured (JSON) logs include the MDC. Registered first in the
 * servlet filter chain by {@code BooksManagementAutoConfiguration}. Not a {@link CorrelationId}
 * method: a servlet filter with final methods can't be proxied, and the id also goes into the
 * response.
 */
public class CorrelationIdFilter extends OncePerRequestFilter {

  public static final String HEADER = "X-Request-Id";
  public static final String MDC_KEY = "correlationId";
  private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String correlationId = correlationId(request.getHeader(HEADER));
    response.setHeader(HEADER, correlationId);
    MDC.put(MDC_KEY, correlationId);
    try {
      chain.doFilter(request, response);
    } finally {
      MDC.remove(MDC_KEY);
    }
  }

  /** The safe id given in a request header ({@code null} if absent), or a new one. */
  public static String correlationId(String header) {
    return header != null && SAFE_ID.matcher(header).matches()
        ? header
        : UUID.randomUUID().toString();
  }
}
