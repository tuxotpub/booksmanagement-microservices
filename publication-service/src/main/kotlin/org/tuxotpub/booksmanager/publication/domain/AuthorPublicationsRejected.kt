package org.tuxotpub.booksmanager.publication.domain

/**
 * Saga reply (compensation request) to author-service: author [authorIsni] added references to
 * [publicationIsbns], but these publications don't exist here, so the links were not made. author-service
 * compensates by removing them from the author.
 */
data class AuthorPublicationsRejected(val authorIsni: String, val publicationIsbns: Set<String>)
