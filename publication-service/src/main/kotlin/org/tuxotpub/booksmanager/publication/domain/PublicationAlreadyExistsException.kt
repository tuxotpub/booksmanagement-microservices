package org.tuxotpub.booksmanager.publication.domain

/** A publication with this ISBN already exists (409). The message is written for the client. */
class PublicationAlreadyExistsException(isbn: Isbn) :
    RuntimeException("A publication with ISBN $isbn already exists.") {
    companion object {
        /** A publication already has this ISBN. */
        fun byIsbn(isbn: Isbn) = PublicationAlreadyExistsException(isbn)
    }
}
