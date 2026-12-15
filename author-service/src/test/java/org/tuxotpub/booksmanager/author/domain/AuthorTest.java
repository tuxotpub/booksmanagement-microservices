package org.tuxotpub.booksmanager.author.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.tuxotpub.booksmanager.author.domain.TestPublications.publication;
import static org.tuxotpub.booksmanager.author.domain.TestPublications.publications;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class AuthorTest {

    private static Author author(Set<Publication> publications, Set<String> pending) {
        return new Author(null, "i", null, null, null, publications, pending);
    }

    @Test
    void addPublication_isIdempotentAndKeepsOrder() {
        Author author = new Author(null, "i", "n", null, null, Set.of())
                .addPublication(publication("c")).addPublication(publication("a")).addPublication(publication("c"));
        assertThat(author.publicationIsbns()).containsExactly("c", "a");
        assertThat(author.publications()).containsExactly(publication("c"), publication("a"));
    }

    @Test
    void addPublication_takesTheNewDetailsUnlessItHasNone() {
        Publication renamed = new Publication("a", "new title", null, null, null);
        Author author = author(publications("a"), Set.of());
        assertThat(author.addPublication(renamed).publications()).containsExactly(renamed);
        // an ISBN without details (message of an older version) keeps the stored copy
        assertThat(author.addPublication(new Publication("a")).publications()).containsExactly(publication("a"));
    }

    @Test
    void publicationsAreUniqueByIsbn_theFirstWins() {
        Publication other = new Publication("a", "other", null, null, null);
        assertThat(author(ordered(publication("a"), other, publication("b")), Set.of()).publications())
                .containsExactly(publication("a"), publication("b"));
    }

    @Test
    void removePublication() {
        Author author = author(publications("a", "b"), Set.of()).removePublication("a");
        assertThat(author.publications()).containsExactly(publication("b"));
    }

    @Test
    void refreshPublication_replacesTheCopyOfAReferencedPublicationOnly() {
        Publication renamed = new Publication("a", "new title", null, null, null);
        Author author = author(publications("a", "b"), Set.of("a"));
        Author refreshed = author.refreshPublication(renamed);
        assertThat(refreshed.publications()).containsExactly(renamed, publication("b"));
        assertThat(refreshed.pendingPublicationIsbns()).containsExactly("a");
        assertThat(author.refreshPublication(publication("z"))).isEqualTo(author);
    }

    @Test
    void requestedOver_newReferencesArePendingKeptOnesKeepTheirStatusAndStoredDetails() {
        Author current = new Author(1L, "0000000121000016", null, null, null, publications("a", "b", "c"), Set.of("c"));
        Publication clientB = new Publication("b", "client title", null, null, null);
        Author requested = new Author(null, "0000000121000016", null, null, null,
                ordered(clientB, publication("c"), publication("d")), Set.of("b"))
                .requestedOver(current);
        assertThat(requested.pendingPublicationIsbns()).containsExactly("c", "d"); // b stays confirmed, c stays pending, d is new
        assertThat(requested.publications()).containsExactly(publication("b"), publication("c"), publication("d"));
        assertThat(requested.id()).isEqualTo(1L); // the identity comes from the stored author
        assertThat(author(publications("e"), Set.of()).requestedOver(null).pendingPublicationIsbns()).containsExactly("e");
    }

    @Test
    void requestedOver_keepsTheIdentityOfTheStoredAuthor() {
        Author current = new Author("0000000121000016").withId(7L);
        Author requested = new Author("0000000121000024").withId(99L).requestedOver(current);
        assertThat(requested.id()).isEqualTo(7L);
        assertThat(requested.isni()).isEqualTo("0000000121000016");
        assertThat(new Author("0000000121000024").withId(99L).requestedOver(null))
                .isEqualTo(new Author("0000000121000024"));
    }

    @Test
    void confirmAndReject() {
        Author x = author(publications("a", "b", "c"), ordered("b", "c"));
        assertThat(x.statusOf("a")).isEqualTo(ReferenceStatus.CONFIRMED);
        assertThat(x.statusOf("b")).isEqualTo(ReferenceStatus.PENDING);
        assertThat(x.confirmPublications(publications("b", "z")).pendingPublicationIsbns()).containsExactly("c");
        // only pending references are compensated: a is confirmed and stays
        assertThat(x.rejectPublications(Set.of("a", "c"))).isEqualTo(author(publications("a", "b"), Set.of("b")));
    }

    @Test
    void confirmPublications_takesTheConfirmedDetails() {
        Publication confirmed = new Publication("b", "real title", "real", null, "book");
        Author x = author(publications("a", "b"), Set.of("b")).confirmPublications(Set.of(confirmed));
        assertThat(x.publications()).containsExactly(publication("a"), confirmed);
        assertThat(x.pendingPublicationIsbns()).isEmpty();
    }

    @Test
    void addConfirmsAndRemoveDropsPendingState() {
        Author x = author(publications("a", "b"), ordered("a", "b"));
        assertThat(x.addPublication(publication("a")).pendingPublicationIsbns()).containsExactly("b");
        assertThat(x.removePublication("b")).isEqualTo(author(publications("a"), Set.of("a")));
    }

    @Test
    void pendingReferencesMustBeReferenced() {
        assertThrows(IllegalArgumentException.class, () -> author(Set.of(), Set.of("a")));
    }

    @SafeVarargs
    private static <T> Set<T> ordered(T... values) {
        return new LinkedHashSet<>(List.of(values));
    }
}
