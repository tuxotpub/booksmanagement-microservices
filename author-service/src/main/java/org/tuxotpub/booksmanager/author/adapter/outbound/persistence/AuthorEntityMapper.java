package org.tuxotpub.booksmanager.author.adapter.outbound.persistence;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.mapstruct.AfterMapping;
import org.mapstruct.BeforeMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.Named;
import org.tuxotpub.booksmanager.author.domain.Author;
import org.tuxotpub.booksmanager.author.domain.Isbn;
import org.tuxotpub.booksmanager.author.domain.Isni;
import org.tuxotpub.booksmanager.author.domain.PublicationReference;

/**
 * Conversions between the persistence types ({@link AuthorEntity}, {@link AuthorRow}) and the
 * domain {@link Author}. MapStruct generates the implementation ({@code AuthorEntityMapperImpl}, a
 * Spring bean); the scalar fields are mapped by name, the references by the {@code default}
 * methods.
 */
@Mapper
public interface AuthorEntityMapper {

  /** Entity -> domain. */
  @Mapping(target = "publications", qualifiedByName = "entityPublications")
  Author toDomain(AuthorEntity entity);

  /** Projection -> domain; {@code references} are the author's own reference rows. */
  @Mapping(target = "publications", source = "references", qualifiedByName = "rowPublications")
  Author toDomain(AuthorRow row, List<AuthorPublicationRow> references);

  /**
   * Domain -> entity: copies {@code author}'s state onto {@code entity} (new or managed) and
   * returns it.
   *
   * <p>Publication references are merged, not replaced ({@link #mergePublications}): kept rows are
   * updated in place (status and details), missing ones are removed (orphanRemoval deletes them)
   * and new ones are added. Keeping the managed rows avoids delete+insert churn and keeps the
   * Envers audit trail meaningful. The id and the audit columns are Hibernate's. MapStruct finds no
   * properties in {@link Author} (a class whose accessors have no {@code get} prefix), hence the
   * expressions.
   */
  @Mapping(target = "id", ignore = true)
  @Mapping(target = "createdOn", ignore = true)
  @Mapping(target = "createdBy", ignore = true)
  @Mapping(target = "updatedOn", ignore = true)
  @Mapping(target = "updatedBy", ignore = true)
  @Mapping(target = "isni", expression = "java(author.isni().value())")
  @Mapping(target = "name", expression = "java(author.name())")
  @Mapping(target = "surname", expression = "java(author.surname())")
  @Mapping(target = "email", expression = "java(author.email())")
  @Mapping(target = "publications", ignore = true)
  AuthorEntity updateFrom(@MappingTarget AuthorEntity entity, Author author);

  /** The stored ISNI as value object ({@link #requireIsni}: it is never missing). */
  default Isni isni(String value) {
    return new Isni(value);
  }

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
    Map<String, PublicationReference> wanted = new LinkedHashMap<>();
    author.publications().forEach(it -> wanted.put(it.isbn().value(), it));
    Set<AuthorPublicationEntity> rows = entity.getPublications();
    rows.removeIf(row -> !wanted.containsKey(row.getPublicationIsbn()));
    rows.forEach(row -> {
      // what remains in wanted has no row yet
      PublicationReference reference = wanted.remove(row.getPublicationIsbn());
      row.setStatus(reference.status());
      row.setDetails(reference);
    });
    wanted.forEach((isbn, reference) -> {
      AuthorPublicationEntity row = new AuthorPublicationEntity(entity, isbn, reference.status());
      row.setDetails(reference);
      rows.add(row);
    });
  }

  /** The publications referenced by the entity's rows, in order. */
  @Named("entityPublications")
  default Set<PublicationReference> entityPublications(Set<AuthorPublicationEntity> references) {
    if (references == null) {
      return Set.of();
    }
    return references.stream()
        .filter(it -> it.getPublicationIsbn() != null)
        .map(it ->
            PublicationReference.builder()
                .isbn(new Isbn(it.getPublicationIsbn()))
                .title(it.getTitle())
                .description(it.getDescription())
                .releaseDate(it.getReleaseDate())
                .type(it.getType())
                .status(it.getStatus())
                .build())
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  /** The publications referenced by the projection's rows, in order. */
  @Named("rowPublications")
  default Set<PublicationReference> rowPublications(List<AuthorPublicationRow> references) {
    if (references == null) {
      return Set.of();
    }
    return references.stream()
        .filter(it -> it.publicationIsbn() != null)
        .map(it ->
            PublicationReference.builder()
                .isbn(new Isbn(it.publicationIsbn()))
                .title(it.title())
                .description(it.description())
                .releaseDate(it.releaseDate())
                .type(it.type())
                .status(it.status())
                .build())
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }
}
