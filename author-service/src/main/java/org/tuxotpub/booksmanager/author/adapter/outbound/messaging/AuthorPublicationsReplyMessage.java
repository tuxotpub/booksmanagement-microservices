package org.tuxotpub.booksmanager.author.adapter.outbound.messaging;

import java.util.Set;

import org.tuxotpub.booksmanager.author.domain.Publication;

/**
 * Answer of publication-service to an {@link AuthorPublicationsChangedMessage}: added publications linked (with their
 * details; only the ISBN if publication-service is of an older version) / unknown.
 */
public record AuthorPublicationsReplyMessage(Set<Publication> confirmedPublications, Set<String> rejectedIsbns) {
}
