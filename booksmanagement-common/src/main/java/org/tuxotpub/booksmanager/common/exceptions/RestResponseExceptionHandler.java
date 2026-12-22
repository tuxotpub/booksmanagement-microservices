package org.tuxotpub.booksmanager.common.exceptions;

import jakarta.validation.ConstraintViolationException;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.TypeMismatchException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Shared error handling of the REST API: every error is answered with an RFC 9457 problem ({@code
 * application/problem+json}, see {@link ApiProblems}).
 *
 * <ul>
 *   <li>Spring MVC's own exceptions (unreadable body, unknown JSON property, method not allowed,
 *       unsupported media type, no such resource, ...) get Spring's standard problem from {@link
 *       ResponseEntityExceptionHandler}, whose details are generic.
 *   <li>Bean validation failures: 400 with the failing fields in {@value ApiProblems#ERRORS} (no
 *       rejected values).
 *   <li>Unique constraint / integrity violations and optimistic-locking failures: 409 with a
 *       generic detail (the database message names tables and constraints: log only).
 *   <li>Missing or invalid access token: 401 with {@code WWW-Authenticate: Bearer}; authenticated
 *       but not allowed: 403. Both come from the security filter chain (see {@code ApiSecurity});
 *       details are generic.
 *   <li>Anything else: 500 with a generic detail; the client gets the correlation id to report it.
 * </ul>
 *
 * <p>Domain exceptions (not found, invalid request) are mapped by each service's own {@code
 * *WebExceptionHandler}, which is ordered before this one. Every response carries the request's
 * correlation id.
 */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
public class RestResponseExceptionHandler extends ResponseEntityExceptionHandler {

  static final String VALIDATION_FAILED = "The request is invalid.";
  static final String CONFLICT =
      "The request conflicts with existing data, e.g. a value that must be unique is already used.";
  static final String CONCURRENT_MODIFICATION =
      "The resource was modified concurrently. Reload it and try again.";
  static final String UNAUTHENTICATED = "Authentication is required: send a valid access token.";
  static final String FORBIDDEN = "You are not allowed to do this.";
  static final String UNEXPECTED =
      "An unexpected error occurred. Please report it with the correlation id.";

  @Override
  protected @Nullable ResponseEntity<Object> handleMethodArgumentNotValid(
      MethodArgumentNotValidException e,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    List<Map<String, String>> errors =
        e.getBindingResult().getAllErrors().stream()
            .map(error ->
                Map.of(
                    "field",
                    error instanceof FieldError fieldError
                        ? fieldError.getField()
                        : error.getObjectName(),
                    "message",
                    String.valueOf(error.getDefaultMessage())))
            .toList();
    return handleExceptionInternal(e, validationProblem(status, errors), headers, status, request);
  }

  /** Constraints on path variables/request parameters (e.g. {@code @Max} on the page size). */
  @Override
  protected @Nullable ResponseEntity<Object> handleHandlerMethodValidationException(
      HandlerMethodValidationException e,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    List<Map<String, String>> errors =
        e.getParameterValidationResults().stream()
            .flatMap(result ->
                result.getResolvableErrors().stream()
                    .map(error ->
                        Map.of(
                            "field", String.valueOf(result.getMethodParameter().getParameterName()),
                            "message", String.valueOf(error.getDefaultMessage()))))
            .toList();
    return handleExceptionInternal(e, validationProblem(status, errors), headers, status, request);
  }

  /** Wrong type of a path variable/parameter: the default detail would echo the rejected value. */
  @Override
  protected @Nullable ResponseEntity<Object> handleTypeMismatch(
      TypeMismatchException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
    Class<?> type = e.getRequiredType();
    String detail =
        "Invalid value for '"
            + e.getPropertyName()
            + "'"
            + (type != null ? ", expected " + type.getSimpleName() : "")
            + ".";
    return handleExceptionInternal(
        e, ProblemDetail.forStatusAndDetail(status, detail), headers, status, request);
  }

  /** Method validation outside of a request body (e.g. {@code @Validated} services). */
  @ExceptionHandler(ConstraintViolationException.class)
  public @Nullable ResponseEntity<Object> handleConstraintViolation(
      ConstraintViolationException e, WebRequest request) {
    List<Map<String, String>> errors =
        e.getConstraintViolations().stream()
            .map(violation ->
                Map.of(
                    "field", violation.getPropertyPath().toString(),
                    "message", violation.getMessage()))
            .toList();
    return handleExceptionInternal(
        e,
        validationProblem(HttpStatus.BAD_REQUEST, errors),
        new HttpHeaders(),
        HttpStatus.BAD_REQUEST,
        request);
  }

  /** Maps a violated database constraint to 409. */
  @ExceptionHandler(DataIntegrityViolationException.class)
  public @Nullable ResponseEntity<Object> handleDataIntegrityViolation(
      DataIntegrityViolationException e, WebRequest request) {
    return problem(e, HttpStatus.CONFLICT, CONFLICT, request);
  }

  /** Maps a concurrent modification to 409. */
  @ExceptionHandler(OptimisticLockingFailureException.class)
  public @Nullable ResponseEntity<Object> handleOptimisticLocking(
      OptimisticLockingFailureException e, WebRequest request) {
    return problem(e, HttpStatus.CONFLICT, CONCURRENT_MODIFICATION, request);
  }

  /**
   * No or an invalid/expired bearer token (RFC 6750). The reason stays in the log; the client only
   * learns that the token was rejected ({@code error="invalid_token"}).
   */
  @ExceptionHandler(AuthenticationException.class)
  public @Nullable ResponseEntity<Object> handleAuthentication(
      AuthenticationException e, WebRequest request) {
    HttpHeaders headers = new HttpHeaders();
    headers.set(
        HttpHeaders.WWW_AUTHENTICATE,
        e instanceof OAuth2AuthenticationException oauth2
            ? "Bearer error=\"" + oauth2.getError().getErrorCode() + "\""
            : "Bearer");
    return handleExceptionInternal(
        e,
        ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, UNAUTHENTICATED),
        headers,
        HttpStatus.UNAUTHORIZED,
        request);
  }

  /** Authenticated, but the role does not allow the request. */
  @ExceptionHandler(AccessDeniedException.class)
  public @Nullable ResponseEntity<Object> handleAccessDenied(
      AccessDeniedException e, WebRequest request) {
    return problem(e, HttpStatus.FORBIDDEN, FORBIDDEN, request);
  }

  /** Catch-all: a bug or an infrastructure failure. Its message stays in the log. */
  @ExceptionHandler(Exception.class)
  public @Nullable ResponseEntity<Object> handleUnexpected(Exception e, WebRequest request) {
    return problem(e, HttpStatus.INTERNAL_SERVER_ERROR, UNEXPECTED, request);
  }

  /** Every response of this handler passes here: log once, add the correlation id. */
  @Override
  protected @Nullable ResponseEntity<Object> handleExceptionInternal(
      Exception e,
      @Nullable Object body,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    ApiProblems.log(status, e, request);
    ResponseEntity<Object> response =
        super.handleExceptionInternal(e, body, headers, status, request);
    if (response != null && response.getBody() instanceof ProblemDetail problem) {
      ApiProblems.complete(problem, request);
    }
    return response;
  }

  private @Nullable ResponseEntity<Object> problem(
      Exception e, HttpStatus status, String detail, WebRequest request) {
    return handleExceptionInternal(
        e, ProblemDetail.forStatusAndDetail(status, detail), new HttpHeaders(), status, request);
  }

  private static ProblemDetail validationProblem(
      HttpStatusCode status, List<Map<String, String>> errors) {
    String detail =
        errors.isEmpty()
            ? VALIDATION_FAILED
            : errors.stream()
                .map(error -> error.get("field") + ": " + error.get("message"))
                .collect(Collectors.joining("; "));
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
    problem.setProperty(ApiProblems.ERRORS, errors);
    return problem;
  }
}
