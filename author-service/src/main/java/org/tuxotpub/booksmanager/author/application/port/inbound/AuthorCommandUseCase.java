package org.tuxotpub.booksmanager.author.application.port.inbound;

import org.tuxotpub.booksmanager.author.domain.Author;
import org.tuxotpub.booksmanager.author.domain.Isni;

/**
 * Driving port: the changes the outside world (e.g. the REST adapter) can make to authors. Reads
 * are in {@link AuthorQueryUseCase}. Authors are identified by their ISNI; the technical id stays
 * inside the service.
 */
public interface AuthorCommandUseCase {

  /** Creates a new author (no id, its references pending) with a not yet used ISNI. */
  Author save(Author author);

  /**
   * Replaces the state (including publication references) of the existing author with {@link
   * Author#isni()} (which cannot change).
   */
  Author update(Author author);

  /** Deletes the author with the given ISNI. */
  void deleteByIsni(Isni isni);
}
