package org.tuxotpub.booksmanager.publication.domain

class PublicationNotFoundException(message: String) : RuntimeException(message) {
    companion object {
        fun byIsbn(isbn: Isbn) =
            PublicationNotFoundException("Publication with ISBN $isbn not found")
    }
}
