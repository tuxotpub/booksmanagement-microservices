package org.tuxotpub.booksmanager.author.application.port.inbound;

import org.tuxotpub.booksmanager.author.domain.Author;
import org.tuxotpub.booksmanager.author.domain.Isni;
import org.tuxotpub.booksmanager.common.paging.PageQuery;
import org.tuxotpub.booksmanager.common.paging.PageResult;

/**
 * Driving port: what the outside world (e.g. the REST adapter) can read about authors, without
 * changing anything. Changes are in {@link AuthorCommandUseCase}. Authors are identified by their
 * ISNI; the technical id stays inside the service.
 */
public interface AuthorQueryUseCase {

  /** The author with the given ISNI. */
  Author findByIsni(Isni isni);

  /** One page of all authors, ordered by ISNI. */
  PageResult<Author> findAll(PageQuery query);

  /** The author with the given email. */
  Author findByEmail(String email);
}
