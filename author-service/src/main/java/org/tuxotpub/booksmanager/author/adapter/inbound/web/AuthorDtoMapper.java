package org.tuxotpub.booksmanager.author.adapter.inbound.web;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;
import org.tuxotpub.booksmanager.author.adapter.mapping.IgnoreAuthorMethods;
import org.tuxotpub.booksmanager.author.domain.Author;
import org.tuxotpub.booksmanager.author.domain.Publication;

/**
 * Conversions between {@link AuthorDto} and the domain {@link Author}. MapStruct generates the
 * implementation ({@code AuthorDtoMapperImpl}, a Spring bean; component model, constructor
 * injection and {@code unmappedTargetPolicy=ERROR} are set as compiler options in the pom).
 */
@Mapper
public interface AuthorDtoMapper {

  /**
   * DTO -> domain (call it on a validated DTO: {@code @Valid}). Text fields, also of the
   * references, are trimmed (the use cases get them as stored); duplicate ISBNs collapse (the first
   * wins); reference status is ignored (the service sets it).
   */
  @Mapping(target = "id", ignore = true)
  @Mapping(target = "pendingPublicationIsbns", ignore = true)
  @Mapping(target = "isni", qualifiedByName = "trim")
  @Mapping(target = "name", qualifiedByName = "trim")
  @Mapping(target = "surname", qualifiedByName = "trim")
  @Mapping(target = "email", qualifiedByName = "trim")
  @Mapping(target = "publications", qualifiedByName = "publications")
  @IgnoreAuthorMethods
  Author toDomain(AuthorDto dto);

  /** Domain -> DTO. */
  @Mapping(target = "publications", source = "author", qualifiedByName = "publicationRefs")
  AuthorDto toDto(Author author);

  /** The trimmed value, or {@code null} for {@code null}. */
  @Named("trim")
  default String trim(String value) {
    return value == null ? null : value.trim();
  }

  /**
   * The publications with trimmed text fields, duplicate ISBNs collapsed (the first wins), order
   * kept.
   */
  @Named("publications")
  default Set<Publication> publications(List<PublicationRefDto> publications) {
    if (publications == null) {
      return Set.of();
    }
    Map<String, Publication> byIsbn = new LinkedHashMap<>();
    publications.stream()
        .filter(it -> it != null && it.isbn() != null)
        .map(it ->
            new Publication(
                it.isbn().trim(),
                trim(it.title()),
                trim(it.description()),
                it.releaseDate(),
                trim(it.type())))
        .forEach(it -> byIsbn.putIfAbsent(it.isbn(), it));
    return new LinkedHashSet<>(byIsbn.values());
  }

  /** Each referenced publication with its saga status. */
  @Named("publicationRefs")
  default List<PublicationRefDto> publicationRefs(Author author) {
    return author.publications().stream()
        .map(it ->
            new PublicationRefDto(
                it.isbn(),
                it.title(),
                it.description(),
                it.releaseDate(),
                it.type(),
                author.statusOf(it.isbn())))
        .toList();
  }
}
