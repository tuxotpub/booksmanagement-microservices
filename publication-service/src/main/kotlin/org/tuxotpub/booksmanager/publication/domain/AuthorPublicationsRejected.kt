package org.tuxotpub.booksmanager.publication.domain

/**
 * Saga reply (compensation request) to author-service: author [authorIsni] added references to
 * [publicationIsbns], but these publications don't exist here, so the links were not made. author-service
 * compensates by marking its references as rejected.
 */
data class AuthorPublicationsRejected(val authorIsni: Isni, val publicationIsbns: Set<Isbn>)
