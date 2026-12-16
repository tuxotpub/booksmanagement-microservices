package org.tuxotpub.booksmanager.publication.domain

/** A publication with this ISBN already exists (409). The message is written for the client. */
class PublicationAlreadyExistsException(isbn: String) :
    RuntimeException("A publication with ISBN $isbn already exists.")
