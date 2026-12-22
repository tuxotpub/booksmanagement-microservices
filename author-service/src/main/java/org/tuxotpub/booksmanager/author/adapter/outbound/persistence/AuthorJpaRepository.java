package org.tuxotpub.booksmanager.author.adapter.outbound.persistence;

import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data repository of the authors. Queries are derived from the method names and read
 * projections ({@link AuthorRow}: only the mapped columns, nothing managed); entities are loaded by
 * id only, to be changed. A projection can't hold the reference collection (the join would repeat
 * the row per reference), so the references of all rows read are fetched with one more query
 * ({@link AuthorPublicationJpaRepository}). That also keeps paging in the database.
 */
public interface AuthorJpaRepository extends JpaRepository<AuthorEntity, Long> {

  /** One page of all authors, without their references. */
  Page<AuthorRow> findAllBy(Pageable pageable);

  /** The author with the given ISNI, without its references. */
  Optional<AuthorRow> findByIsni(String isni);

  /** Whether an author with the given ISNI exists. */
  boolean existsByIsni(String isni);

  /**
   * Derived delete: loads the entity and removes it (cascade to the references, audited by Envers).
   */
  void deleteByIsni(String isni);

  /** The author with the given email, without its references. */
  Optional<AuthorRow> findByEmail(String email);
}
