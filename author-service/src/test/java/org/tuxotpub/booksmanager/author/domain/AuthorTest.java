package org.tuxotpub.booksmanager.author.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.tuxotpub.booksmanager.author.domain.TestAuthors.pendingIsbns;
import static org.tuxotpub.booksmanager.author.domain.TestAuthors.withPending;
import static org.tuxotpub.booksmanager.author.domain.TestPublications.isbns;
import static org.tuxotpub.booksmanager.author.domain.TestPublications.publication;
import static org.tuxotpub.booksmanager.author.domain.TestPublications.publications;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AuthorTest {

  private static Author author(Set<PublicationReference> publications, String... pending) {
    return withPending(
        Author.builder().isni(new Isni("i")).publications(publications).build(), pending);
  }

  private static Author author(String isni) {
    return Author.builder().isni(new Isni(isni)).build();
  }

  @Test
  void addPublication_isIdempotentAndKeepsOrder() {
    Author author =
        Author.builder().isni(new Isni("i")).name("n").build()
            .addPublication(publication("c"))
            .addPublication(publication("a"))
            .addPublication(publication("c"));
    assertThat(author.publicationIsbns()).extracting(Isbn::value).containsExactly("c", "a");
    assertThat(author.publications())
        .usingRecursiveFieldByFieldElementComparator()
        .containsExactly(publication("c"), publication("a"));
  }

  @Test
  void addPublication_takesTheNewDetailsUnlessItHasNone() {
    PublicationReference renamed = publication("a", "new title");
    Author author = author(publications("a"));
    assertThat(author.addPublication(renamed).publications())
        .usingRecursiveFieldByFieldElementComparator()
        .containsExactly(renamed);
    // an ISBN without details (message of an older version) keeps the stored copy
    assertThat(author.addPublication(publication("a", null)).publications())
        .usingRecursiveFieldByFieldElementComparator()
        .containsExactly(publication("a"));
  }

  @Test
  void anIsbnIsReferencedOnlyOnce() {
    // references with the same ISBN are equal, whatever their details: a set can't hold both
    assertThat(author(ordered(publication("a"), publication("a", "other"))).publications())
        .hasSize(1);
  }

  @Test
  void removePublication() {
    Author author = author(publications("a", "b")).removePublication(new Isbn("a"));
    assertThat(author.publications())
        .usingRecursiveFieldByFieldElementComparator()
        .containsExactly(publication("b"));
  }

  @Test
  void refreshPublication_replacesTheCopyOfReferencedPublicationOnly() {
    PublicationReference renamed = publication("a", "new title");
    Author author = author(publications("a", "b"), "a");
    Author refreshed = author.refreshPublication(renamed);
    assertThat(refreshed.publications())
        .usingRecursiveFieldByFieldElementComparator()
        .containsExactly(renamed.pending(), publication("b"));
    assertThat(pendingIsbns(refreshed)).containsExactly("a");
    assertThat(author.refreshPublication(publication("z")).hasSameStateAs(author)).isTrue();
  }

  @Test
  void requestedOver_newReferencesArePendingKeptOnesKeepTheirStatusAndStoredDetails() {
    Author current = author(publications("a", "b", "c"), "c").withId(1L);
    PublicationReference clientB = publication("b", "client title");
    Author requested =
        author(ordered(clientB, publication("c"), publication("d")), "b").requestedOver(current);
    assertThat(pendingIsbns(requested))
        .containsExactly("c", "d"); // b stays confirmed, c stays pending, d is new
    assertThat(requested.publications())
        .usingRecursiveFieldByFieldElementComparator()
        .containsExactly(
            publication("b"), publication("c").pending(), publication("d").pending());
    assertThat(requested.id()).isEqualTo(1L); // the identity comes from the stored author
  }

  @Test
  void requestedOver_keepsTheIdentityOfTheStoredAuthor() {
    Author current = author("0000000121000016").withId(7L);
    Author requested = author("0000000121000024").withId(99L).requestedOver(current);
    assertThat(requested.id()).isEqualTo(7L);
    assertThat(requested.isni()).isEqualTo(new Isni("0000000121000016"));
  }

  @Test
  void confirmAndReject() {
    Author x = author(publications("a", "b", "c"), "b", "c");
    assertThat(x.publications())
        .extracting(PublicationReference::status)
        .containsExactly(
            ReferenceStatus.CONFIRMED, ReferenceStatus.PENDING, ReferenceStatus.PENDING);
    assertThat(pendingIsbns(x.confirmPublications(publications("b", "z"))))
        .containsExactly("c");
    // only pending references are compensated: a stays confirmed
    Author rejected = x.rejectPublications(isbns("a", "c"));
    assertThat(rejected.publications())
        .extracting(PublicationReference::status)
        .containsExactly(
            ReferenceStatus.CONFIRMED, ReferenceStatus.PENDING, ReferenceStatus.REJECTED);
    assertThat(rejected.rejectPublications(isbns("a", "c")).hasSameStateAs(rejected)).isTrue();
  }

  @Test
  void rejectedPublication_isKeptByAnUpdateAndConfirmedByLaterLink() {
    Author rejected = author(publications("a", "b"), "b").rejectPublications(isbns("b"));
    assertThat(author(publications("a", "b")).requestedOver(rejected).hasSameStateAs(rejected))
        .isTrue();
    assertThat(rejected.addPublication(publication("b")))
        .usingRecursiveComparison()
        .isEqualTo(author(publications("a", "b")));
  }

  @Test
  void hasLinkedPublications_ignoresRejectedOnes() {
    Author pending = author(publications("a"), "a");
    assertThat(pending.hasLinkedPublications()).isTrue();
    assertThat(author(publications("a")).hasLinkedPublications()).isTrue();
    assertThat(pending.rejectPublications(isbns("a")).hasLinkedPublications()).isFalse();
    assertThat(author(publications()).hasLinkedPublications()).isFalse();
  }

  @Test
  void confirmPublications_takesTheConfirmedDetails() {
    PublicationReference confirmed = publication("b", "real title", "real", null, "book");
    Author x = author(publications("a", "b"), "b").confirmPublications(Set.of(confirmed));
    assertThat(x.publications())
        .usingRecursiveFieldByFieldElementComparator()
        .containsExactly(publication("a"), confirmed);
    assertThat(pendingIsbns(x)).isEmpty();
  }

  @Test
  void addConfirmsAndRemoveDropsPendingState() {
    Author x = author(publications("a", "b"), "a", "b");
    assertThat(pendingIsbns(x.addPublication(publication("a")))).containsExactly("b");
    assertThat(x.removePublication(new Isbn("b")))
        .usingRecursiveComparison()
        .isEqualTo(author(publications("a"), "a"));
  }

  /** Every field set; override one to get an author that differs only in it. */
  private static Author.AuthorBuilder complete() {
    return Author.builder()
        .id(1L)
        .isni(new Isni("i"))
        .name("n")
        .surname("s")
        .email("e")
        .publications(ordered(publication("a").pending(), publication("b")));
  }

  @Test
  void equality_isTheIsniOnly() {
    Author author = complete().build();
    Author changed =
        Author.builder()
            .id(2L)
            .isni(new Isni("i"))
            .name("x")
            .surname("y")
            .email("z")
            .publications(publications("b"))
            .build();
    assertThat(changed).isEqualTo(author).hasSameHashCodeAs(author);
    assertThat(complete().isni(new Isni("other")).build()).isNotEqualTo(author);
  }

  @Test
  void hasSameStateAs_comparesEveryField() {
    Author author = complete().build();
    // the order of the references doesn't matter
    Set<PublicationReference> reordered = ordered(publication("b"), publication("a").pending());
    assertThat(author.hasSameStateAs(complete().publications(reordered).build())).isTrue();
    assertThat(
            List.of(
                complete().id(2L).build(),
                complete().isni(new Isni("x")).build(),
                complete().name("x").build(),
                complete().surname("x").build(),
                complete().email("x").build(),
                complete().publications(ordered(publication("a").pending())).build(),
                complete()
                    .publications(ordered(publication("a").pending(), publication("c")))
                    .build(),
                // the same ISBNs, but another status or other details
                complete().publications(publications("a", "b")).build(),
                complete()
                    .publications(ordered(publication("a").pending(), publication("b", "x")))
                    .build()))
        .noneMatch(author::hasSameStateAs);
  }

  @Test
  void hasNoPublicationsByDefault() {
    assertThat(author("i").publications()).isEmpty();
  }

  @SafeVarargs
  private static <T> Set<T> ordered(T... values) {
    return new LinkedHashSet<>(List.of(values));
  }
}
