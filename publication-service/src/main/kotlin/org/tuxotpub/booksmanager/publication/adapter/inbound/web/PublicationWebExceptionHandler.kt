package org.tuxotpub.booksmanager.publication.adapter.inbound.web

import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.context.request.WebRequest
import org.tuxotpub.booksmanager.common.exceptions.ApiProblems
import org.tuxotpub.booksmanager.publication.domain.PublicationAlreadyExistsException
import org.tuxotpub.booksmanager.publication.domain.PublicationNotFoundException

/**
 * Maps this service's domain exceptions to RFC 9457 problems. Their messages are written for the client, so they
 * are the `detail`. Ordered before the shared RestResponseExceptionHandler, whose catch-all would answer 500.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class PublicationWebExceptionHandler {

    @ExceptionHandler(PublicationNotFoundException::class)
    fun handleNotFound(e: PublicationNotFoundException, request: WebRequest): ProblemDetail =
        ApiProblems.of(HttpStatus.NOT_FOUND, e.message, e, request)

    @ExceptionHandler(PublicationAlreadyExistsException::class)
    fun handleAlreadyExists(
        e: PublicationAlreadyExistsException,
        request: WebRequest
    ): ProblemDetail = ApiProblems.of(HttpStatus.CONFLICT, e.message, e, request)
}
