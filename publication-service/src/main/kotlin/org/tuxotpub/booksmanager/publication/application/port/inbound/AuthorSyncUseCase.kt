package org.tuxotpub.booksmanager.publication.application.port.inbound

import org.tuxotpub.booksmanager.publication.domain.AuthorReference
import org.tuxotpub.booksmanager.publication.domain.Isbn
import org.tuxotpub.booksmanager.publication.domain.Isni

/**
 * Driving port for author-service's saga messages: the publication side of the reference saga.
 * Each `*Changed` event is answered with a `*Confirmed` reply for the added references that could be made (the
 * originator marks them confirmed) and a `*Rejected` reply for the others (the originator compensates).
 * Both directions run over Kafka: author-service's changes and its replies to this service's changes arrive on its
 * topics, this service's changes and replies go to its own. Authors are identified by ISNI, publications by ISBN; the
 * messages also carry the details of the sender's own aggregate, which the receiver copies onto its references.
 */
interface AuthorSyncUseCase {

    /**
     * Saga participant: [author] (ISNI + its current details) now references the publications [addedIsbns] and no
     * longer [removedIsbns]; add / remove it on those publications (added ones as confirmed) and refresh its details
     * on the publications [keptIsbns]. Replies with `AuthorPublicationsConfirmed` (with their details) for the added
     * publications that exist and `AuthorPublicationsRejected` for those that don't; removed or kept publications
     * that don't exist are skipped.
     * A publication whose last linked author is removed (e.g. its only author was deleted) is deleted, even if
     * rejected references remain.
     * Idempotent (a repeated call publishes the same replies). Publishes no `PublicationAuthorsChanged` (that would
     * echo the change back).
     */
    fun onAuthorPublicationsChanged(
        author: AuthorReference,
        addedIsbns: Set<Isbn>,
        removedIsbns: Set<Isbn>,
        keptIsbns: Set<Isbn> = emptySet()
    )

    /**
     * Saga confirmation: author-service linked [confirmed]; they are no longer pending and get author-service's
     * details. Idempotent.
     */
    fun onPublicationAuthorsConfirmed(isbn: Isbn, confirmed: Set<AuthorReference>)

    /**
     * Saga compensation: author-service rejected [rejectedIsnis] (they don't exist there), so mark them as
     * rejected on publication [isbn] if still pending. Idempotent; publishes nothing (the other side never linked them).
     */
    fun onPublicationAuthorsRejected(isbn: Isbn, rejectedIsnis: Set<Isni>)
}
