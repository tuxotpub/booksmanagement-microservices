package org.tuxotpub.booksmanager.author.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.tuxotpub.booksmanager.author.domain.TestPublications.publication;
import static org.tuxotpub.booksmanager.author.domain.TestPublications.publications;

import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.tuxotpub.booksmanager.author.domain.Author;
import org.tuxotpub.booksmanager.author.domain.Publication;
import org.tuxotpub.booksmanager.author.domain.ReferenceStatus;

class AuthorEntityMapperTest {

  private static final String ISNI = "0000000121000016";

  private final AuthorEntityMapper mapper = new AuthorEntityMapperImpl();

  private Author toDomain(AuthorEntity entity) {
    return mapper.toDomain(entity);
  }

  private Author toDomain(AuthorRow row, List<AuthorPublicationRow> references) {
    return mapper.toDomain(row, references);
  }

  private AuthorEntity updateFrom(AuthorEntity entity, Author author) {
    return mapper.updateFrom(entity, author);
  }

  private static Set<Publication> ordered(String... isbns) {
    return publications(isbns);
  }

  private static AuthorPublicationEntity reference(AuthorEntity entity, String isbn) {
    return entity.getPublications().stream()
        .filter(it -> it.getPublicationIsbn().equals(isbn))
        .findFirst()
        .orElseThrow();
  }

  @Test
  void newEntityFromDomain_setsBackReferences() {
    AuthorEntity entity =
        updateFrom(
            new AuthorEntity(), new Author(null, ISNI, "n", "s", "e@test.com", ordered("a", "b")));

    assertThat(entity.getId()).isNull();
    assertThat(entity.getIsni()).isEqualTo(ISNI);
    assertThat(entity.getEmail()).isEqualTo("e@test.com");
    assertThat(entity.getPublications())
        .extracting(AuthorPublicationEntity::getPublicationIsbn)
        .containsExactly("a", "b");
    assertThat(entity.getPublications())
        .extracting(AuthorPublicationEntity::getTitle)
        .containsExactly("title a", "title b");
    AuthorPublicationEntity a = reference(entity, "a");
    assertThat(a.getDescription()).isEqualTo("description a");
    assertThat(a.getReleaseDate()).isEqualTo(LocalDate.of(2020, 1, 2));
    assertThat(a.getType()).isEqualTo("book");
    entity.getPublications().forEach(it -> assertThat(it.getAuthor()).isSameAs(entity));
  }

  @Test
  void updateFrom_mergesReferencesInPlace() {
    AuthorEntity entity =
        updateFrom(
            new AuthorEntity(),
            new Author(null, ISNI, "old", null, "old@test.com", ordered("a", "b", "c")));
    final Set<AuthorPublicationEntity> collection = entity.getPublications();
    AuthorPublicationEntity kept = reference(entity, "b");

    Publication renamed = new Publication("b", "renamed", null, null, null);
    updateFrom(
        entity,
        new Author(
            1L,
            ISNI,
            "new",
            null,
            "new@test.com",
            new LinkedHashSet<>(List.of(renamed, publication("d")))));

    assertThat(entity.getName()).isEqualTo("new");
    assertThat(kept.getTitle()).isEqualTo("renamed"); // details updated in place
    assertThat(kept.getDescription()).isNull();
    assertThat(entity.getPublications())
        .isSameAs(collection); // managed collection instance kept (orphanRemoval)
    assertThat(entity.getPublications())
        .extracting(AuthorPublicationEntity::getPublicationIsbn)
        .containsExactlyInAnyOrder("b", "d");
    assertThat(entity.getPublications())
        .contains(kept); // unchanged reference row kept, not re-created
  }

  @Test
  void toDomain_ofAnEntity() {
    AuthorEntity entity =
        updateFrom(
            new AuthorEntity(), new Author(null, ISNI, "n", "s", "e@test.com", ordered("e", "f")));
    entity.setId(3L);

    assertThat(toDomain(entity))
        .isEqualTo(new Author(3L, ISNI, "n", "s", "e@test.com", publications("e", "f")));
  }

  @Test
  void referenceStatusIsMappedAndUpdatedInPlace() {
    AuthorEntity entity =
        updateFrom(
            new AuthorEntity(),
            new Author(null, "i", null, null, null, ordered("a", "b"), Set.of("b")));
    assertThat(
            entity.getPublications().stream()
                .collect(
                    Collectors.toMap(
                        AuthorPublicationEntity::getPublicationIsbn,
                        AuthorPublicationEntity::getStatus)))
        .containsEntry("a", ReferenceStatus.CONFIRMED)
        .containsEntry("b", ReferenceStatus.PENDING);
    assertThat(toDomain(entity).pendingPublicationIsbns()).containsExactly("b");

    AuthorPublicationEntity row = reference(entity, "b");
    updateFrom(entity, new Author(null, "i", null, null, null, ordered("a", "b"))); // confirmed

    assertThat(entity.getPublications()).contains(row); // same row, only its status changed
    assertThat(row.getStatus()).isEqualTo(ReferenceStatus.CONFIRMED);
    assertThat(toDomain(entity).pendingPublicationIsbns()).isEmpty();
  }

  @Test
  void projectionToDomain_mapsFieldsAndReferences() {
    List<AuthorPublicationRow> references =
        List.of(
            new AuthorPublicationRow(
                1L,
                "isbn-1",
                "title isbn-1",
                "description isbn-1",
                LocalDate.of(2020, 1, 2),
                "book",
                ReferenceStatus.CONFIRMED),
            new AuthorPublicationRow(
                1L, "isbn-2", null, null, null, null, ReferenceStatus.PENDING)); // no copy yet

    Author author = toDomain(new AuthorRow(1L, ISNI, "name", "surname", "a@b.c"), references);

    assertThat(author)
        .isEqualTo(
            new Author(
                1L,
                ISNI,
                "name",
                "surname",
                "a@b.c",
                Set.of(publication("isbn-1"), new Publication("isbn-2")),
                Set.of("isbn-2")));
  }

  @Test
  void toDomain_ofAnEntityWithoutIsni_fails() {
    AuthorEntity entity = new AuthorEntity();
    entity.setId(7L);

    assertThatThrownBy(() -> toDomain(entity))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("Author 7 has no ISNI");
  }
}
