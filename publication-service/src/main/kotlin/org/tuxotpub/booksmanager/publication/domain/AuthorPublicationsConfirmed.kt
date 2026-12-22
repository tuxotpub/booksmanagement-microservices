package org.tuxotpub.booksmanager.publication.domain

/**
 * Saga reply to author-service: author [authorIsni] added references to [publications]; these publications exist and
 * now reference the author too, so author-service marks the references confirmed and takes over their details
 * (ISBN, title, ...; this service owns them, their authors don't matter). At most one publication per ISBN.
 */
data class AuthorPublicationsConfirmed(val authorIsni: String, val publications: Set<Publication>) {
    init {
        require(publications.size == publicationIsbns.size) { "Publications confirmed twice" }
    }

    val publicationIsbns: Set<String> get() = publications.mapTo(LinkedHashSet()) { it.isbn }
}
