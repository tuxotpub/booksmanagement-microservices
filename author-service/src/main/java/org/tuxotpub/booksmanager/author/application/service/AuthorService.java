package org.tuxotpub.booksmanager.author.application.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.tuxotpub.booksmanager.author.application.port.inbound.AuthorCommandUseCase;
import org.tuxotpub.booksmanager.author.application.port.inbound.AuthorQueryUseCase;
import org.tuxotpub.booksmanager.author.application.port.outbound.AuthorEventPublisherPort;
import org.tuxotpub.booksmanager.author.application.port.outbound.AuthorRepositoryPort;
import org.tuxotpub.booksmanager.author.domain.Author;
import org.tuxotpub.booksmanager.author.domain.AuthorAlreadyExistsException;
import org.tuxotpub.booksmanager.author.domain.AuthorNotFoundException;
import org.tuxotpub.booksmanager.author.domain.AuthorPublicationsChanged;
import org.tuxotpub.booksmanager.author.domain.Isni;
import org.tuxotpub.booksmanager.common.paging.PageQuery;
import org.tuxotpub.booksmanager.common.paging.PageResult;

/**
 * Implements the author use cases on top of the {@link AuthorRepositoryPort}; owns the transaction
 * boundary. Authors are identified by their ISNI (required, immutable); the database id stays
 * internal. Every change of an author's publication references, and every change of its details
 * while it has references, is published (in the same transaction) as an {@link
 * AuthorPublicationsChanged} event, so publication-service can update its side (its references and
 * its copy of the author's details). Added references are pending until publication-service
 * confirms them (saga, see {@link PublicationSyncService}).
 */
@Slf4j
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class AuthorService implements AuthorCommandUseCase, AuthorQueryUseCase {

  private final AuthorRepositoryPort authorRepository;
  private final AuthorEventPublisherPort eventPublisher;

  @Override
  @Transactional
  public Author save(Author author) {
    Isni isni = author.isni();
    authorRepository.findByIsni(isni).ifPresent(existing -> {
      throw AuthorAlreadyExistsException.byIsni(isni);
    });
    Author saved = authorRepository.save(author);
    publishChanges(null, saved);
    log.info("Created author {}", isni);
    return saved;
  }

  @Override
  @Transactional
  public Author update(Author author) {
    Isni isni = author.isni();
    Author existing =
        authorRepository
            .findByIsni(isni)
            .orElseThrow(() -> AuthorNotFoundException.byIsni(isni));
    Author saved = authorRepository.save(author.requestedOver(existing));
    publishChanges(existing, saved);
    log.info("Updated author {}", isni);
    return saved;
  }

  /**
   * Not read-only, so it reads from the primary database: the answer is cached, and a read replica
   * that lags behind would put an outdated state into the cache.
   */
  @Override
  @Transactional
  public Author findByIsni(Isni isni) {
    return authorRepository
        .findByIsni(isni)
        .orElseThrow(() -> AuthorNotFoundException.byIsni(isni));
  }

  @Override
  public PageResult<Author> findAll(PageQuery query) {
    return authorRepository.findAll(query);
  }

  @Override
  public Author findByEmail(String email) {
    return authorRepository
        .findByEmail(email)
        .orElseThrow(() -> AuthorNotFoundException.byEmail(email));
  }

  @Override
  @Transactional
  public void deleteByIsni(Isni isni) {
    Author existing =
        authorRepository
            .findByIsni(isni)
            .orElseThrow(() -> AuthorNotFoundException.byIsni(isni));
    authorRepository.deleteByIsni(existing.isni());
    publishChanges(existing, null);
    log.info("Deleted author {}", existing.isni());
  }

  /**
   * Publishes the change of the references, and of the details where there are references to
   * update.
   */
  private void publishChanges(Author before, Author after) {
    AuthorPublicationsChanged event = AuthorPublicationsChanged.of(before, after);
    if (!event.isEmpty()) {
      eventPublisher.publish(event);
    }
  }
}
