package org.tuxotpub.booksmanager.author.adapter.outbound.persistence;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.mapstruct.AfterMapping;
import org.mapstruct.BeforeMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.Named;
import org.tuxotpub.booksmanager.author.adapter.mapping.IgnoreAuthorMethods;
import org.tuxotpub.booksmanager.author.domain.Author;
import org.tuxotpub.booksmanager.author.domain.Publication;
import org.tuxotpub.booksmanager.author.domain.ReferenceStatus;

/**
 * Conversions between the persistence types ({@link AuthorEntity}, {@link AuthorRow}) and the
 * domain {@link Author}. MapStruct generates the implementation ({@code AuthorEntityMapperImpl}, a
 * Spring bean); the scalar fields are mapped by name, the references by the {@code default}
 * methods.
 */
@Mapper
public interface AuthorEntityMapper {

  /** Entity -> domain. */
  @IgnoreAuthorMethods
  @Mapping(target = "publications", qualifiedByName = "entityPublications")
  @Mapping(
      target = "pendingPublicationIsbns",
      source = "publications",
      qualifiedByName = "pendingEntityIsbns")
  Author toDomain(AuthorEntity entity);

  /** Projection -> domain; {@code references} are the author's own reference rows. */
  @IgnoreAuthorMethods
  @Mapping(target = "publications", source = "references", qualifiedByName = "rowPublications")
  @Mapping(
      target = "pendingPublicationIsbns",
      source = "references",
      qualifiedByName = "pendingRowIsbns")
  Author toDomain(AuthorRow row, List<AuthorPublicationRow> references);

  /**
   * Domain -> entity: copies {@code author}'s state onto {@code entity} (new or managed) and
   * returns it.
   *
   * <p>Publication references are merged, not replaced ({@link #mergePublications}): kept rows are
   * updated in place (status and details), missing ones are removed (orphanRemoval deletes them)
   * and new ones are added. Keeping the managed rows avoids delete+insert churn and keeps the
   * Envers audit trail meaningful. The id and the audit columns are Hibernate's.
   */
  @Mapping(target = "id", ignore = true)
  @Mapping(target = "createdOn", ignore = true)
  @Mapping(target = "createdBy", ignore = true)
  @Mapping(target = "updatedOn", ignore = true)
  @Mapping(target = "updatedBy", ignore = true)
  @Mapping(target = "publications", ignore = true)
  AuthorEntity updateFrom(@MappingTarget AuthorEntity entity, Author author);

  /** Fails if a stored author has no ISNI. */
  @BeforeMapping
  default void requireIsni(AuthorEntity entity) {
    // MapStruct calls this before its own null check
    if (entity != null && entity.getIsni() == null) {
      throw new IllegalStateException("Author " + entity.getId() + " has no ISNI");
    }
  }

  /** Merges the author's references into the entity's rows, in place. */
  @AfterMapping
  default void mergePublications(@MappingTarget AuthorEntity entity, Author author) {
    Map<String, Publication> wanted = new LinkedHashMap<>();
    author.publications().forEach(publication -> wanted.put(publication.isbn(), publication));
    Set<AuthorPublicationEntity> publications = entity.getPublications();
    publications.removeIf(row -> !wanted.containsKey(row.getPublicationIsbn()));
    publications.forEach(row -> {
      row.setStatus(author.statusOf(row.getPublicationIsbn()));
      row.setDetails(wanted.get(row.getPublicationIsbn()));
    });
    Set<String> present =
        isbns(publications, AuthorPublicationEntity::getPublicationIsbn, it -> true);
    wanted.values().stream()
        .filter(publication -> !present.contains(publication.isbn()))
        .forEach(publication -> {
          AuthorPublicationEntity row =
              new AuthorPublicationEntity(
                  entity, publication.isbn(), author.statusOf(publication.isbn()));
          row.setDetails(publication);
          publications.add(row);
        });
  }

  /** The publications referenced by the entity's rows, in order. */
  @Named("entityPublications")
  default Set<Publication> entityPublications(Set<AuthorPublicationEntity> references) {
    if (references == null) {
      return Set.of();
    }
    return references.stream()
        .filter(it -> it.getPublicationIsbn() != null)
        .map(it ->
            new Publication(
                it.getPublicationIsbn(),
                it.getTitle(),
                it.getDescription(),
                it.getReleaseDate(),
                it.getType()))
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  /** The ISBNs of the entity's pending rows. */
  @Named("pendingEntityIsbns")
  default Set<String> pendingEntityIsbns(Set<AuthorPublicationEntity> references) {
    return isbns(
        references,
        AuthorPublicationEntity::getPublicationIsbn,
        it -> it.getStatus() == ReferenceStatus.PENDING);
  }

  /** The publications referenced by the projection's rows, in order. */
  @Named("rowPublications")
  default Set<Publication> rowPublications(List<AuthorPublicationRow> references) {
    if (references == null) {
      return Set.of();
    }
    return references.stream()
        .filter(it -> it.publicationIsbn() != null)
        .map(it ->
            new Publication(
                it.publicationIsbn(), it.title(), it.description(), it.releaseDate(), it.type()))
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  /** The ISBNs of the projection's pending rows. */
  @Named("pendingRowIsbns")
  default Set<String> pendingRowIsbns(List<AuthorPublicationRow> references) {
    return isbns(
        references,
        AuthorPublicationRow::publicationIsbn,
        it -> it.status() == ReferenceStatus.PENDING);
  }

  /** The ISBNs of the {@code references} that match {@code filter}, without nulls, order kept. */
  private static <T> Set<String> isbns(
      Collection<T> references, Function<T, String> isbn, Predicate<T> filter) {
    if (references == null) {
      return Set.of();
    }
    return references.stream()
        .filter(filter)
        .map(isbn)
        .filter(Objects::nonNull)
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }
}
