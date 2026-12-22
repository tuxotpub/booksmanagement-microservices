package org.tuxotpub.booksmanager.author.application.port.outbound;

import java.util.Optional;
import org.tuxotpub.booksmanager.author.domain.Author;
import org.tuxotpub.booksmanager.common.paging.PageQuery;
import org.tuxotpub.booksmanager.common.paging.PageResult;

/** Driven port: persistence of {@link Author}s, implemented by an outbound adapter. */
public interface AuthorRepositoryPort {

  /** Inserts when {@link Author#id()} is null, otherwise updates the stored author in place. */
  Author save(Author author);

  /** The author with the given ISNI, if there is one. */
  Optional<Author> findByIsni(String isni);

  /** One page of all authors, ordered by ISNI. */
  PageResult<Author> findAll(PageQuery query);

  /** The author with the given email, if there is one. */
  Optional<Author> findByEmail(String email);

  /** Whether an author with the given ISNI exists. */
  boolean existsByIsni(String isni);

  /** Deletes the author with the given ISNI. */
  void deleteByIsni(String isni);
}
