package org.tuxotpub.booksmanager.author.adapter.outbound.persistence;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.tuxotpub.booksmanager.author.application.port.outbound.AuthorRepositoryPort;
import org.tuxotpub.booksmanager.author.domain.Author;
import org.tuxotpub.booksmanager.author.domain.Isni;
import org.tuxotpub.booksmanager.common.paging.PageQuery;
import org.tuxotpub.booksmanager.common.paging.PageResult;
import org.tuxotpub.booksmanager.common.paging.SortOrder;

/** Outbound adapter: implements {@link AuthorRepositoryPort} with JPA. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
@RequiredArgsConstructor
public class AuthorPersistenceAdapter implements AuthorRepositoryPort {

  /**
   * Last criteria of every list: by public key; the id decides between rows without one (legacy),
   * so pages neither overlap nor skip.
   */
  private static final Sort ORDER = Sort.by("isni", "id");

  private final AuthorJpaRepository jpaRepository;
  private final AuthorPublicationJpaRepository referenceRepository;
  private final AuthorEntityMapper mapper;

  @Override
  public Author save(Author author) {
    AuthorEntity entity =
        author.id() == null
            ? new AuthorEntity()
            : jpaRepository
                .findById(author.id())
                .orElseThrow(
                    () -> new IllegalStateException("Author " + author.id() + " no longer exists"));
    return mapper.toDomain(jpaRepository.save(mapper.updateFrom(entity, author)));
  }

  @Override
  public Optional<Author> findByIsni(Isni isni) {
    return jpaRepository
        .findByIsni(isni.value())
        .map(row -> withReferences(List.of(row)).getFirst());
  }

  @Override
  public PageResult<Author> findAll(PageQuery query) {
    Page<AuthorRow> rows = jpaRepository.findAllBy(toPageable(query));
    return new PageResult<>(withReferences(rows.getContent()), rows.getTotalElements());
  }

  @Override
  public Optional<Author> findByEmail(String email) {
    return jpaRepository.findByEmail(email).map(row -> withReferences(List.of(row)).getFirst());
  }

  @Override
  public void deleteByIsni(Isni isni) {
    // the entity itself, not a derived deleteByIsni: only then Spring Data publishes its events
    jpaRepository
        .findByIsni(isni.value())
        .flatMap(row -> jpaRepository.findById(row.id()))
        .ifPresent(jpaRepository::delete);
  }

  /**
   * The page of {@code query} in its order, then by {@link #ORDER}. The domain property names are
   * the entity's (the web adapter lets only those through); nulls last on H2 and PostgreSQL alike.
   */
  private static PageRequest toPageable(PageQuery query) {
    Sort sort =
        Sort.by(query.sort().stream().map(AuthorPersistenceAdapter::toOrder).toList()).and(ORDER);
    return PageRequest.of(query.page(), query.size(), sort);
  }

  private static Sort.Order toOrder(SortOrder order) {
    Sort.Direction direction = order.descending() ? Sort.Direction.DESC : Sort.Direction.ASC;
    return new Sort.Order(direction, order.property()).nullsLast();
  }

  /**
   * The authors of {@code rows} (same order) with their references, which are read with a single
   * query.
   */
  private List<Author> withReferences(List<AuthorRow> rows) {
    if (rows.isEmpty()) {
      return List.of();
    }
    Map<Long, List<AuthorPublicationRow>> references =
        referenceRepository
            .findByAuthorIdInOrderByPublicationIsbn(rows.stream().map(AuthorRow::id).toList())
            .stream()
            .collect(Collectors.groupingBy(AuthorPublicationRow::authorId));
    return rows.stream()
        .map(row -> mapper.toDomain(row, references.getOrDefault(row.id(), List.of())))
        .toList();
  }
}
