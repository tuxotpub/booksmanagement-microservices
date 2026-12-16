package org.tuxotpub.booksmanager.publication.domain

class PublicationNotFoundException(message: String) : RuntimeException(message) {
    companion object {
        fun byIsbn(isbn: String) =
            PublicationNotFoundException("Publication with ISBN $isbn not found")
    }
}
