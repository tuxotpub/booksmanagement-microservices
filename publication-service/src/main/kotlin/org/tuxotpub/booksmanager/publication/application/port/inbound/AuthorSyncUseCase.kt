package org.tuxotpub.booksmanager.publication.application.port.inbound

import org.tuxotpub.booksmanager.publication.domain.Author
import org.tuxotpub.booksmanager.publication.domain.AuthorPublicationsReply

/**
 * Driving port for author-service's saga calls (gRPC): the publication side of the reference saga.
 * An author's reference change is answered with the added references that could be made (the originator marks them
 * confirmed) and those that couldn't (the originator compensates); see [AuthorPublicationsReply].
 * Authors are identified by ISNI, publications by ISBN; the calls also carry the details of author-service's
 * authors, which are copied onto the references.
 */
interface AuthorSyncUseCase {

    /**
     * Saga participant: [author] (ISNI + its current details) now references the publications [addedIsbns] and no
     * longer [removedIsbns]; add / remove it on those publications (added ones as confirmed) and refresh its details
     * on the publications [keptIsbns]. Returns the added publications that exist as confirmed (with their details)
     * and those that don't as rejected; removed or kept publications that don't exist are skipped.
     * A publication whose last author is removed (e.g. its only author was deleted) is deleted.
     * Idempotent (a repeated call returns the same reply). Publishes no `PublicationAuthorsChanged` (that would echo
     * the change back).
     */
    fun onAuthorPublicationsChanged(
        author: Author,
        addedIsbns: Set<String>,
        removedIsbns: Set<String>,
        keptIsbns: Set<String> = emptySet(),
    ): AuthorPublicationsReply

    /**
     * Saga confirmation: author-service linked [confirmed]; they are no longer pending and get author-service's
     * details. Idempotent.
     */
    fun onPublicationAuthorsConfirmed(isbn: String, confirmed: Set<Author>)

    /**
     * Saga compensation: author-service rejected [rejectedIsnis] (they don't exist there), so remove them from
     * publication [isbn] if still pending. Idempotent; publishes nothing (the other side never linked them).
     */
    fun onPublicationAuthorsRejected(isbn: String, rejectedIsnis: Set<String>)
}
