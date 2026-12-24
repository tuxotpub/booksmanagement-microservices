package org.tuxotpub.booksmanager.author.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.tuxotpub.booksmanager.author.domain.TestPublications.isbns;
import static org.tuxotpub.booksmanager.author.domain.TestPublications.publications;

import java.util.Set;
import org.junit.jupiter.api.Test;

class AuthorPublicationsChangedTest {

  private static final Isni ISNI = new Isni("0000000121000016");

  private static Author author(String name, String... isbns) {
    return Author.builder()
        .id(1L)
        .isni(ISNI)
        .name(name)
        .surname("surname")
        .email("email")
        .publications(publications(isbns))
        .build();
  }

  @Test
  void of_isTheDiffOfTheReferencesWithTheAuthorsDetails() {
    AuthorPublicationsChanged event =
        AuthorPublicationsChanged.of(author("n", "a", "b", "c"), author("n", "b", "c", "d"));
    assertThat(event)
        .isEqualTo(
            new AuthorPublicationsChanged(
                ISNI, "n", "surname", "email", isbns("d"), isbns("a"), Set.of()));
    assertThat(event.isEmpty()).isFalse();
  }

  @Test
  void of_createdAndDeleted() {
    assertThat(AuthorPublicationsChanged.of(null, author("n", "e")).addedPublicationIsbns())
        .containsExactly(new Isbn("e"));
    AuthorPublicationsChanged deleted = AuthorPublicationsChanged.of(author("n", "e"), null);
    assertThat(deleted.removedPublicationIsbns()).containsExactly(new Isbn("e"));
    assertThat(deleted.name()).isEqualTo("n");
  }

  @Test
  void of_unchangedIsEmpty() {
    assertThat(AuthorPublicationsChanged.of(author("n", "a", "b"), author("n", "b", "a")).isEmpty())
        .isTrue();
  }

  @Test
  void of_changedDetailsListTheKeptReferences() {
    AuthorPublicationsChanged event =
        AuthorPublicationsChanged.of(author("n", "a", "b"), author("renamed", "b", "c"));
    assertThat(event.keptPublicationIsbns()).containsExactly(new Isbn("b"));
    assertThat(event.addedPublicationIsbns()).containsExactly(new Isbn("c"));
    assertThat(event.name()).isEqualTo("renamed");
    assertThat(event.isEmpty()).isFalse();
  }
}
