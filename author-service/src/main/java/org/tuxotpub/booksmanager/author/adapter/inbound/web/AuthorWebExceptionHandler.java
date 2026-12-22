package org.tuxotpub.booksmanager.author.adapter.inbound.web;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.tuxotpub.booksmanager.author.domain.AuthorAlreadyExistsException;
import org.tuxotpub.booksmanager.author.domain.AuthorNotFoundException;
import org.tuxotpub.booksmanager.common.exceptions.ApiProblems;

/**
 * Maps this service's domain exceptions to RFC 9457 problems. Their messages are written for the
 * client, so they are the {@code detail}. Ordered before the shared RestResponseExceptionHandler,
 * whose catch-all would answer 500.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class AuthorWebExceptionHandler {

  /** Maps an unknown author to 404. */
  @ExceptionHandler(AuthorNotFoundException.class)
  public ProblemDetail handleNotFound(AuthorNotFoundException e, WebRequest request) {
    return ApiProblems.of(HttpStatus.NOT_FOUND, e.getMessage(), e, request);
  }

  /** Maps a duplicate ISNI to 409. */
  @ExceptionHandler(AuthorAlreadyExistsException.class)
  public ProblemDetail handleAlreadyExists(AuthorAlreadyExistsException e, WebRequest request) {
    return ApiProblems.of(HttpStatus.CONFLICT, e.getMessage(), e, request);
  }
}
