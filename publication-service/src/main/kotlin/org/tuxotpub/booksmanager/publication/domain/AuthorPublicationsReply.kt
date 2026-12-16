package org.tuxotpub.booksmanager.publication.domain

/**
 * Saga reply to author-service's change of author [authorIsni]'s publication references: of the publications it
 * added, [confirmedPublications] exist and now reference the author too (author-service marks its references
 * confirmed and takes over their details: ISBN, title, ...; their authors don't matter); [rejectedPublicationIsbns]
 * don't exist here, so the links were not made (author-service compensates by removing them from the author).
 * Returned to author-service as the answer of its (gRPC) call.
 */
data class AuthorPublicationsReply(
    val authorIsni: String,
    val confirmedPublications: List<Publication> = emptyList(),
    val rejectedPublicationIsbns: Set<String> = emptySet()
) {
    val confirmedPublicationIsbns: Set<String> get() = confirmedPublications.mapTo(
        LinkedHashSet()
    ) {
        it.isbn
    }
}
