package org.tuxotpub.booksmanager.author.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.tuxotpub.booksmanager.author.domain.Author;
import org.tuxotpub.booksmanager.author.domain.Publication;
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
                new PublicationRefDto("isbn1", "Duplicate", null, null, null),
                new PublicationRefDto(
                    " isbn2", "Title2", null, null, null, ReferenceStatus.CONFIRMED)));

    assertThat(mapper.toDomain(dto))
        .isEqualTo(
            new Author(
                null,
                "0000000121000016",
                "Name",
                "Surname",
                "a@test.com",
                Set.of(
                    new Publication("isbn1", "Title1", "Description", DATE, "book"),
                    new Publication("isbn2", "Title2", null, null, null))));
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
        new Author(
                1L,
                "i",
                "n",
                "s",
                "e",
                Set.of(new Publication("isbn1", "Title1", "d", DATE, "book")))
            .withPendingPublicationIsbns(Set.of("isbn1"));

    assertThat(mapper.toDto(author).publications())
        .containsExactly(
            new PublicationRefDto("isbn1", "Title1", "d", DATE, "book", ReferenceStatus.PENDING));
  }
}
