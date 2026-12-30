package org.tuxotpub.booksmanager.author.application.service;

import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.tuxotpub.booksmanager.author.application.port.inbound.PublicationSyncUseCase;
import org.tuxotpub.booksmanager.author.application.port.outbound.AuthorEventPublisherPort;
import org.tuxotpub.booksmanager.author.application.port.outbound.AuthorRepositoryPort;
import org.tuxotpub.booksmanager.author.domain.Author;
import org.tuxotpub.booksmanager.author.domain.Isbn;
import org.tuxotpub.booksmanager.author.domain.Isni;
import org.tuxotpub.booksmanager.author.domain.PublicationAuthorsConfirmed;
import org.tuxotpub.booksmanager.author.domain.PublicationAuthorsRejected;
import org.tuxotpub.booksmanager.author.domain.PublicationReference;

/**
 * Author side of the reference saga: applies publication-service's reference changes and its
 * publications' details (replying with a confirmation, with the authors' details, for the linked
 * authors and a rejection for unknown ones), confirms this service's pending references that
 * publication-service linked and marks those it rejected. An author who loses their last linked
 * publication (pending or confirmed, rejected ones don't count) is deleted. Never publishes an
 * {@code AuthorPublicationsChanged}, so nothing echoes back.
 */
@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class PublicationSyncService implements PublicationSyncUseCase {

  private final AuthorRepositoryPort authorRepository;
  private final AuthorEventPublisherPort eventPublisher;

  @Override
  public void onPublicationAuthorsChanged(
      PublicationReference publication,
      Set<Isni> addedAuthorIsnis,
      Set<Isni> removedAuthorIsnis,
      Set<Isni> keptAuthorIsnis) {
    Isbn isbn = publication.isbn();
    Set<Author> confirmed = new LinkedHashSet<>();
    Set<Isni> rejected = new LinkedHashSet<>();
    Set<Isni> changed = new LinkedHashSet<>(addedAuthorIsnis);
    changed.addAll(removedAuthorIsnis);
    changed.addAll(keptAuthorIsnis);
    for (Isni isni : changed) {
      boolean added = addedAuthorIsnis.contains(isni);
      boolean removed = !added && removedAuthorIsnis.contains(isni);
      Optional<Author> found = authorRepository.findByIsni(isni);
      if (found.isEmpty()) {
        if (added) {
          rejected.add(isni);
        }
        continue;
      }
      Author author = found.get();
      if (added) {
        confirmed.add(author);
      }
      Author synced =
          added
              ? author.addPublication(publication)
              : removed ? author.removePublication(isbn) : author.refreshPublication(publication);
      if (synced.hasSameStateAs(author)) {
        continue;
      }
      if (author.hasLinkedPublications() && !synced.hasLinkedPublications()) {
        // no author without linked publications: it was the last one
        authorRepository.deleteByIsni(isni);
        log.info("Deleted author {}: its last publication {} was removed", isni, isbn);
      } else {
        authorRepository.save(synced);
      }
    }
    if (!confirmed.isEmpty()) {
      eventPublisher.publish(new PublicationAuthorsConfirmed(isbn, confirmed));
    }
    if (!rejected.isEmpty()) {
      log.info("Rejecting unknown authors {} referenced by publication {}", rejected, isbn);
      eventPublisher.publish(new PublicationAuthorsRejected(isbn, rejected));
    }
  }

  @Override
  public void onAuthorPublicationsConfirmed(
      Isni authorIsni, Set<PublicationReference> confirmedPublications) {
    authorRepository
        .findByIsni(authorIsni)
        .ifPresent(author -> {
          Author confirmed = author.confirmPublications(confirmedPublications);
          if (!confirmed.hasSameStateAs(author)) {
            authorRepository.save(confirmed);
          }
        });
  }

  @Override
  public void onAuthorPublicationsRejected(Isni authorIsni, Set<Isbn> rejectedIsbns) {
    authorRepository
        .findByIsni(authorIsni)
        .ifPresent(author -> {
          Author compensated = author.rejectPublications(rejectedIsbns);
          if (!compensated.hasSameStateAs(author)) {
            log.info(
                "Compensating author {}: marking pending references {} as rejected",
                authorIsni,
                rejectedIsbns);
            authorRepository.save(compensated);
          }
        });
  }
}
