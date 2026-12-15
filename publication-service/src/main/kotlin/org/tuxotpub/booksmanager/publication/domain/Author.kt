package org.tuxotpub.booksmanager.publication.domain

/**
 * An author of author-service as a publication knows it: its public key [isni] plus a copy of its details.
 * author-service owns them; this copy is taken from the client while the reference is pending and replaced by
 * author-service's own data when it confirms the reference or the author changes (saga, see `AuthorSyncService`).
 * Rows stored before the copy existed have only the ISNI (details null).
 */
data class Author(
    val isni: String,
    val name: String? = null,
    val surname: String? = null,
    val email: String? = null,
)
