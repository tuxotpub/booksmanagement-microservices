package org.tuxotpub.booksmanager.author.adapter.outbound.persistence;

import java.util.Collection;
import java.util.List;

import org.springframework.data.repository.Repository;

/**
 * Spring Data repository of the publication references of the authors; read-only, they are written through
 * {@link AuthorEntity}.
 */
public interface AuthorPublicationJpaRepository extends Repository<AuthorPublicationEntity, Long> {

    List<AuthorPublicationRow> findByAuthorIdInOrderByPublicationIsbn(Collection<Long> authorIds);
}
