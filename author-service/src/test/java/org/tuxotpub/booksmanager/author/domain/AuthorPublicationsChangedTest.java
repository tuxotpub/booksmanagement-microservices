package org.tuxotpub.booksmanager.author.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.tuxotpub.booksmanager.author.domain.TestPublications.publications;

import java.util.Set;

import org.junit.jupiter.api.Test;

class AuthorPublicationsChangedTest {

    private static final String ISNI = "0000000121000016";

    private static Author author(String name, String... isbns) {
        return new Author(1L, ISNI, name, "surname", "email", publications(isbns));
    }

    @Test
    void of_isTheDiffOfTheReferencesWithTheAuthorsDetails() {
        AuthorPublicationsChanged event = AuthorPublicationsChanged.of(author("n", "a", "b", "c"), author("n", "b", "c", "d"));
        assertThat(event).isEqualTo(new AuthorPublicationsChanged(
                ISNI, "n", "surname", "email", Set.of("d"), Set.of("a"), Set.of()));
        assertThat(event.isEmpty()).isFalse();
    }

    @Test
    void of_createdAndDeleted() {
        assertThat(AuthorPublicationsChanged.of(null, author("n", "e")).addedPublicationIsbns()).containsExactly("e");
        AuthorPublicationsChanged deleted = AuthorPublicationsChanged.of(author("n", "e"), null);
        assertThat(deleted.removedPublicationIsbns()).containsExactly("e");
        assertThat(deleted.name()).isEqualTo("n");
    }

    @Test
    void of_unchangedIsEmpty() {
        assertThat(AuthorPublicationsChanged.of(author("n", "a", "b"), author("n", "b", "a")).isEmpty()).isTrue();
    }

    @Test
    void of_changedDetailsListTheKeptReferences() {
        AuthorPublicationsChanged event = AuthorPublicationsChanged.of(author("n", "a", "b"), author("renamed", "b", "c"));
        assertThat(event.keptPublicationIsbns()).containsExactly("b");
        assertThat(event.addedPublicationIsbns()).containsExactly("c");
        assertThat(event.name()).isEqualTo("renamed");
        assertThat(event.isEmpty()).isFalse();
    }
}
