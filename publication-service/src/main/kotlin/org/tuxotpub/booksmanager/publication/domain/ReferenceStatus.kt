package org.tuxotpub.booksmanager.publication.domain

/** Saga state of a reference to an aggregate of the other service. */
enum class ReferenceStatus {
    /** Added here, not yet confirmed by the other service. */
    PENDING,

    /** The other service confirmed (or itself created) the link. */
    CONFIRMED,
}
