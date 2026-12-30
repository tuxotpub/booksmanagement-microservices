package org.tuxotpub.booksmanager.publication.domain

/**
 * A publication's reference to an author of author-service (entity inside the [Publication] aggregate, immutable): the
 * author's public key [isni], a copy of its details and the saga [status] of the link.
 *
 * author-service owns the details; the copy is taken from the client while the reference is pending and replaced by
 * author-service's own data when it confirms the reference or the author changes (saga, see `AuthorSyncService`).
 * Rows stored before the copy existed have only the ISNI (details null).
 *
 * Two references are equal if they have the same ISNI, so a set holds an author only once. Compare the details and the
 * status with [hasSameStateAs].
 */
class AuthorReference(
    val isni: Isni,
    val name: String? = null,
    val surname: String? = null,
    val email: String? = null,
    /** Whether author-service confirmed or rejected the link; pending until it says so. */
    val status: ReferenceStatus = ReferenceStatus.PENDING
) {
    /** Whether author-service has neither confirmed nor rejected the link yet. */
    val isPending: Boolean get() = status == ReferenceStatus.PENDING

    /** Whether author-service rejected the link (it doesn't know the author). */
    val isRejected: Boolean get() = status == ReferenceStatus.REJECTED

    /** A copy that awaits author-service's confirmation. */
    fun pending(): AuthorReference = withStatus(ReferenceStatus.PENDING)

    /** A copy that author-service confirmed. */
    fun confirmed(): AuthorReference = withStatus(ReferenceStatus.CONFIRMED)

    /** A copy that author-service rejected. */
    fun rejected(): AuthorReference = withStatus(ReferenceStatus.REJECTED)

    /**
     * A copy with the details of [update] (same ISNI) and this status. An update without details (only its ISNI, e.g.
     * from a message of an older version) changes nothing.
     */
    fun withDetailsOf(update: AuthorReference): AuthorReference = if (update.name == null) {
        this
    } else {
        AuthorReference(
            isni = isni,
            name = update.name,
            surname = update.surname,
            email = update.email,
            status = status
        )
    }

    /** Whether all properties are equal, not only the ISNI. */
    fun hasSameStateAs(other: AuthorReference): Boolean = isni == other.isni &&
        name == other.name &&
        surname == other.surname &&
        email == other.email &&
        status == other.status

    /** Reference to the same author: same ISNI. */
    override fun equals(other: Any?): Boolean =
        this === other || (other is AuthorReference && isni == other.isni)

    override fun hashCode(): Int = isni.hashCode()

    override fun toString(): String =
        "AuthorReference(isni=$isni, name=$name, surname=$surname, email=$email, status=$status)"

    private fun withStatus(status: ReferenceStatus) = AuthorReference(
        isni = isni,
        name = name,
        surname = surname,
        email = email,
        status = status
    )
}
