package org.tuxotpub.booksmanager.author.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.tuxotpub.booksmanager.author.domain.TestPublications.publication;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.tuxotpub.booksmanager.author.domain.Author;
import org.tuxotpub.booksmanager.author.domain.Isni;
import org.tuxotpub.booksmanager.author.domain.ReferenceStatus;

class AuthorDtoMapperTest {

  private static final LocalDate DATE = LocalDate.of(2020, 1, 2);

  private final AuthorDtoMapper mapper = new AuthorDtoMapperImpl();

  @Test
  void toDomain_trimsTextFieldsAndReferences() {
    AuthorDto dto =
        new AuthorDto(
            " 0000000121000016 ",
            " Name ",
            "\tSurname\n",
            " a@test.com ",
            List.of(
                new PublicationRefDto(" isbn1 ", " Title1 ", " Description ", DATE, " book "),
                new PublicationRefDto(
                    " isbn2", "Title2", null, null, null, ReferenceStatus.CONFIRMED)));

    assertThat(mapper.toDomain(dto))
        .usingRecursiveComparison()
        .isEqualTo(
            Author.builder()
                .isni(new Isni("0000000121000016"))
                .name("Name")
                .surname("Surname")
                .email("a@test.com")
                .publications(
                    Set.of(
                        publication("isbn1", "Title1", "Description", DATE, "book").pending(),
                        publication("isbn2", "Title2").pending()))
                .build());
  }

  @Test
  void toDomain_keepsMissingFieldsNull() {
    Author author = mapper.toDomain(new AuthorDto("i", null, null, null, null));

    assertThat(author.name()).isNull();
    assertThat(author.publications()).isEmpty();
  }

  @Test
  void toDto_mapsThePublicationsWithTheirStatus() {
    Author author =
        Author.builder()
            .id(1L)
            .isni(new Isni("i"))
            .name("n")
            .surname("s")
            .email("e")
            .publications(Set.of(publication("isbn1", "Title1", "d", DATE, "book").pending()))
            .build();

    assertThat(mapper.toDto(author).publications())
        .containsExactly(
            new PublicationRefDto("isbn1", "Title1", "d", DATE, "book", ReferenceStatus.PENDING));
  }
}
