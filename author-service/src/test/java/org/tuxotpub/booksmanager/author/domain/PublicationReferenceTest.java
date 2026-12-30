package org.tuxotpub.booksmanager.author.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.tuxotpub.booksmanager.author.domain.TestPublications.publication;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class PublicationReferenceTest {

  private static final LocalDate DATE = LocalDate.of(2020, 1, 2);

  @Test
  void isPendingByDefault() {
    assertThat(PublicationReference.builder().isbn(new Isbn("a")).build().isPending()).isTrue();
  }

  @Test
  void equality_isTheIsbnOnly() {
    PublicationReference reference = publication("a");
    assertThat(publication("a", "other").pending())
        .isEqualTo(reference)
        .hasSameHashCodeAs(reference);
    assertThat(publication("b")).isNotEqualTo(reference);
  }

  @Test
  void hasSameStateAs_comparesEveryField() {
    PublicationReference reference = publication("a", "t", "d", DATE, "book");
    assertThat(reference.hasSameStateAs(publication("a", "t", "d", DATE, "book"))).isTrue();
    assertThat(
            List.of(
                publication("x", "t", "d", DATE, "book"),
                publication("a", "x", "d", DATE, "book"),
                publication("a", "t", "x", DATE, "book"),
                publication("a", "t", "d", null, "book"),
                publication("a", "t", "d", DATE, "x"),
                reference.pending(),
                reference.rejected()))
        .noneMatch(reference::hasSameStateAs);
  }

  @Test
  void withDetailsOf_keepsTheStatusAndIgnoresAnUpdateWithoutDetails() {
    PublicationReference pending = publication("a").pending();
    assertThat(
            pending
                .withDetailsOf(publication("a", "new"))
                .hasSameStateAs(publication("a", "new").pending()))
        .isTrue();
    assertThat(pending.withDetailsOf(publication("a", null))).isSameAs(pending);
  }

  @Test
  void keysAreNotBlankAndPrintAsThePlainKey() {
    assertThrows(NullPointerException.class, () -> new Isbn(null));
    assertThrows(NullPointerException.class, () -> new Isni(null));
    assertThrows(IllegalArgumentException.class, () -> new Isbn(" "));
    assertThrows(IllegalArgumentException.class, () -> new Isni(" "));
    assertThat(new Isbn("a")).hasToString("a").isEqualTo(new Isbn("a"));
    assertThat(new Isni("a")).hasToString("a").isEqualTo(new Isni("a"));
  }
}
