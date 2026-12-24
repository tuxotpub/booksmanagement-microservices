package org.tuxotpub.booksmanager.author.adapter.inbound.web;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;
import org.tuxotpub.booksmanager.author.domain.Author;
import org.tuxotpub.booksmanager.author.domain.Isbn;
import org.tuxotpub.booksmanager.author.domain.Isni;
import org.tuxotpub.booksmanager.author.domain.PublicationReference;

/**
 * Conversions between {@link AuthorDto} and the domain {@link Author}. MapStruct generates the
 * implementation ({@code AuthorDtoMapperImpl}, a Spring bean; component model, constructor
 * injection and {@code unmappedTargetPolicy=ERROR} are set as compiler options in the pom).
 */
@Mapper
public interface AuthorDtoMapper {

  /**
   * DTO -> domain (call it on a validated DTO: {@code @Valid}). Text fields, also of the
   * references, are trimmed (the use cases get them as stored); reference status is ignored: all
   * are pending, the default (an update keeps that of stored ones: {@link Author#requestedOver}).
   */
  @Mapping(target = "id", ignore = true)
  @Mapping(target = "name", qualifiedByName = "trim")
  @Mapping(target = "surname", qualifiedByName = "trim")
  @Mapping(target = "email", qualifiedByName = "trim")
  @Mapping(target = "publications", qualifiedByName = "publications")
  Author toDomain(AuthorDto dto);

  /**
   * Domain -> DTO. MapStruct finds no properties in {@link Author} (a class whose accessors have no
   * {@code get} prefix), hence the expressions.
   */
  @Mapping(target = "isni", expression = "java(author.isni().value())")
  @Mapping(target = "name", expression = "java(author.name())")
  @Mapping(target = "surname", expression = "java(author.surname())")
  @Mapping(target = "email", expression = "java(author.email())")
  @Mapping(target = "publications", source = "author", qualifiedByName = "publicationRefs")
  AuthorDto toDto(Author author);

  /** The trimmed ISNI as value object, or {@code null} for {@code null}. */
  default Isni isni(String value) {
    return value == null ? null : new Isni(value.trim());
  }

  /** The trimmed value, or {@code null} for {@code null}. */
  @Named("trim")
  default String trim(String value) {
    return value == null ? null : value.trim();
  }

  /** The publications with trimmed text fields, order kept. */
  @Named("publications")
  default Set<PublicationReference> publications(List<PublicationRefDto> publications) {
    if (publications == null) {
      return Set.of();
    }
    return publications.stream()
        .filter(it -> it != null && it.isbn() != null)
        .map(it ->
            PublicationReference.builder()
                .isbn(new Isbn(it.isbn().trim()))
                .title(trim(it.title()))
                .description(trim(it.description()))
                .releaseDate(it.releaseDate())
                .type(trim(it.type()))
                .build())
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  /** Each referenced publication with its saga status. */
  @Named("publicationRefs")
  default List<PublicationRefDto> publicationRefs(Author author) {
    return author.publications().stream()
        .map(it ->
            new PublicationRefDto(
                it.isbn().value(),
                it.title(),
                it.description(),
                it.releaseDate(),
                it.type(),
                it.status()))
        .toList();
  }
}
