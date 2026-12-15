package org.tuxotpub.booksmanager.author.adapter.outbound.persistence;

import java.time.LocalDate;

import org.tuxotpub.booksmanager.author.domain.ReferenceStatus;

/** Projection of {@link AuthorPublicationEntity}; {@code authorId} is the path {@code author.id}. */
public record AuthorPublicationRow(
        Long authorId,
        String publicationIsbn,
        String title,
        String description,
        LocalDate releaseDate,
        String type,
        ReferenceStatus status) {
}
