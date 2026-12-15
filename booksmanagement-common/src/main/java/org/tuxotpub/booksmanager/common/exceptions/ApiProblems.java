package org.tuxotpub.booksmanager.common.exceptions;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.tuxotpub.booksmanager.common.logging.CorrelationIdFilter;

import java.net.URI;

/**
 * Builds and logs the API's error responses: RFC 9457 {@link ProblemDetail}s
 * ({@code application/problem+json}: {@code type}, {@code title}, {@code status}, {@code detail}, {@code instance}),
 * extended with {@value #CORRELATION_ID} (the request's id in the logs, see {@link CorrelationIdFilter}) and, for
 * validation failures, {@value #ERRORS}.
 * <p>
 * Security rule: {@code detail} is a message written for the client. It is never an exception message from a
 * library or the database (SQL, class names, internals); those go to the log only.
 */
public final class ApiProblems {

    /** Extension member: correlation id of the request, to find its log lines. */
    public static final String CORRELATION_ID = "correlationId";
    /** Extension member of validation problems: list of {@code {field, message}}, without the rejected values. */
    public static final String ERRORS = "errors";

    private static final Logger log = LoggerFactory.getLogger(ApiProblems.class);

    private ApiProblems() {
    }

    /** A problem with a client-safe {@code detail} for the current request (instance, correlation id). */
    public static ProblemDetail create(HttpStatusCode status, String detail, WebRequest request) {
        return complete(ProblemDetail.forStatusAndDetail(status, detail), request);
    }

    /** Logs {@code e} for {@code status} (see {@link #log}) and returns {@link #create the problem} to answer with. */
    public static ProblemDetail of(HttpStatusCode status, String detail, Exception e, WebRequest request) {
        log(status, e, request);
        return create(status, detail, request);
    }

    /** Sets {@code instance} (the request path, without query) if missing and adds the correlation id. */
    static ProblemDetail complete(ProblemDetail problem, WebRequest request) {
        if (problem.getInstance() == null && request instanceof ServletWebRequest servletRequest) {
            problem.setInstance(URI.create(servletRequest.getRequest().getRequestURI()));
        }
        String correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);
        if (correlationId != null) {
            problem.setProperty(CORRELATION_ID, correlationId);
        }
        return problem;
    }

    /**
     * Client error (4xx): WARN with the exception's message only (a stack trace would only show validation code).
     * Server error (5xx): ERROR with the stack trace.
     */
    static void log(HttpStatusCode status, Exception e, WebRequest request) {
        String uri = request.getDescription(false);
        if (status.is5xxServerError()) {
            log.error("{} {}: unexpected {}", status.value(), uri, e.getClass().getSimpleName(), e);
        } else {
            log.warn("{} {}: {}: {}", status.value(), uri, e.getClass().getSimpleName(), e.getMessage());
        }
    }
}
