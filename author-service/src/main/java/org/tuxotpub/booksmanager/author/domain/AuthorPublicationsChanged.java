package org.tuxotpub.booksmanager.author.domain;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Domain event: the publication references, or the details, of the author with ISNI {@code
 * authorIsni} changed.
 *
 * <p>Carries the difference, so the receiver (publication-service) can apply it idempotently: add
 * the author (with its details {@code name}, {@code surname}, {@code email}) to every publication
 * in {@code addedPublicationIsbns}, remove it from every one in {@code removedPublicationIsbns} and
 * refresh its details on every one in {@code keptPublicationIsbns} (the unchanged references, only
 * listed when the details changed). Only public keys (ISNI, ISBN), never database ids.
 */
public record AuthorPublicationsChanged(
    Isni authorIsni,
    String name,
    String surname,
    String email,
    Set<Isbn> addedPublicationIsbns,
    Set<Isbn> removedPublicationIsbns,
    Set<Isbn> keptPublicationIsbns) {

  /** Requires the ISNI and copies the ISBN sets, keeping their order. */
  public AuthorPublicationsChanged {
    Objects.requireNonNull(authorIsni, "authorIsni");
    addedPublicationIsbns = orderedCopy(addedPublicationIsbns);
    removedPublicationIsbns = orderedCopy(removedPublicationIsbns);
    keptPublicationIsbns = orderedCopy(keptPublicationIsbns);
  }

  /**
   * The change from {@code before} to {@code after} (null before = created, null after = deleted;
   * not both). The kept references are listed only if the author's details changed.
   */
  public static AuthorPublicationsChanged of(Author before, Author after) {
    Set<Isbn> beforeIsbns = before == null ? Set.of() : before.publicationIsbns();
    Set<Isbn> afterIsbns = after == null ? Set.of() : after.publicationIsbns();
    Set<Isbn> added = new LinkedHashSet<>(afterIsbns);
    added.removeAll(beforeIsbns);
    Set<Isbn> removed = new LinkedHashSet<>(beforeIsbns);
    removed.removeAll(afterIsbns);
    Set<Isbn> kept = new LinkedHashSet<>();
    if (before != null && after != null && !sameDetails(before, after)) {
      kept.addAll(afterIsbns);
      kept.retainAll(beforeIsbns);
    }
    Author current = after != null ? after : Objects.requireNonNull(before, "before or after");
    return new AuthorPublicationsChanged(
        current.isni(), current.name(), current.surname(), current.email(), added, removed, kept);
  }

  /** Nothing for the receiver to do. */
  public boolean isEmpty() {
    return addedPublicationIsbns.isEmpty()
        && removedPublicationIsbns.isEmpty()
        && keptPublicationIsbns.isEmpty();
  }

  private static boolean sameDetails(Author a, Author b) {
    return Objects.equals(a.name(), b.name())
        && Objects.equals(a.surname(), b.surname())
        && Objects.equals(a.email(), b.email());
  }

  private static Set<Isbn> orderedCopy(Set<Isbn> values) {
    return values == null ? Set.of() : Collections.unmodifiableSet(new LinkedHashSet<>(values));
  }
}
