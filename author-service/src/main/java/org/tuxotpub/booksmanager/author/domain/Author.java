package org.tuxotpub.booksmanager.author.domain;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/**
 * Author aggregate (domain model, framework-free, immutable).
 *
 * <p>{@code id} is the technical (database) id and never leaves this service; clients and
 * publication-service know an author by its {@code isni} (ISNI, set on creation, immutable).
 *
 * <p>Publications are owned by publication-service; an author holds a copy of each referenced one
 * ({@link Publication}: ISBN + details). A reference added by a client stays {@link
 * ReferenceStatus#PENDING} (in {@code pendingPublicationIsbns}) until publication-service confirms
 * it (saga, which also replaces the client's copy of the details by publication-service's); if
 * publication-service rejects it, it is removed again.
 *
 * @param publications all referenced publications, pending or confirmed, at most one per ISBN (the
 *     first wins; insertion order kept)
 * @param pendingPublicationIsbns the references still awaiting publication-service's confirmation
 *     (subset of the ISBNs of {@code publications})
 */
public record Author(
    Long id,
    String isni,
    String name,
    String surname,
    String email,
    Set<Publication> publications,
    Set<String> pendingPublicationIsbns) {

  /** Requires the ISNI, copies the references and checks that every pending ISBN is referenced. */
  public Author {
    Objects.requireNonNull(isni, "isni");
    publications = byIsbn(publications);
    pendingPublicationIsbns = orderedCopy(pendingPublicationIsbns);
    Set<String> isbns = isbns(publications);
    if (!isbns.containsAll(pendingPublicationIsbns)) {
      throw new IllegalArgumentException(
          "Pending publications " + minus(pendingPublicationIsbns, isbns) + " are not referenced");
    }
  }

  /** An author without pending references. */
  public Author(
      Long id,
      String isni,
      String name,
      String surname,
      String email,
      Set<Publication> publications) {
    this(id, isni, name, surname, email, publications, Set.of());
  }

  /** An author with nothing but its ISNI. */
  public Author(String isni) {
    this(null, isni, null, null, null, Set.of(), Set.of());
  }

  /** The ISBNs of the referenced publications, pending or confirmed (order kept). */
  public Set<String> publicationIsbns() {
    return isbns(publications);
  }

  /** A copy with the given database id. */
  public Author withId(Long id) {
    return new Author(id, isni, name, surname, email, publications, pendingPublicationIsbns);
  }

  /** A copy in which exactly the given references are pending. */
  public Author withPendingPublicationIsbns(Set<String> pendingPublicationIsbns) {
    return new Author(id, isni, name, surname, email, publications, pendingPublicationIsbns);
  }

  /** Status of a referenced publication (call only for ISBNs in {@link #publicationIsbns()}). */
  public ReferenceStatus statusOf(String isbn) {
    return pendingPublicationIsbns.contains(isbn)
        ? ReferenceStatus.PENDING
        : ReferenceStatus.CONFIRMED;
  }

  /**
   * Adds a confirmed reference, or confirms a pending one (publication-service linked it); a known
   * publication gets the details of {@code publication}. Idempotent.
   */
  public Author addPublication(Publication publication) {
    Map<String, Publication> result = toMap(publications);
    result.put(publication.isbn(), merged(result.get(publication.isbn()), publication));
    return withReferences(
        result.values(), minus(pendingPublicationIsbns, Set.of(publication.isbn())));
  }

  /** A copy without the reference to the given publication. */
  public Author removePublication(String isbn) {
    Map<String, Publication> result = toMap(publications);
    result.remove(isbn);
    return withReferences(result.values(), minus(pendingPublicationIsbns, Set.of(isbn)));
  }

  /**
   * Takes over publication-service's current details of a publication: replaces the copy if the
   * publication is referenced (its status is kept), otherwise changes nothing.
   */
  public Author refreshPublication(Publication publication) {
    return withReferences(replaced(List.of(publication)), pendingPublicationIsbns);
  }

  /**
   * Saga confirmation: those of {@code confirmed} that are pending become confirmed; the referenced
   * ones get their details (publication-service's own).
   */
  public Author confirmPublications(Collection<Publication> confirmed) {
    Set<String> isbns = isbns(confirmed);
    return withReferences(replaced(confirmed), minus(pendingPublicationIsbns, isbns));
  }

  /**
   * Saga compensation: removes those of {@code isbns} that are still pending; confirmed ones are
   * kept.
   */
  public Author rejectPublications(Set<String> isbns) {
    Set<String> rejected =
        pendingPublicationIsbns.stream()
            .filter(isbns::contains)
            .collect(Collectors.toCollection(LinkedHashSet::new));
    Map<String, Publication> result = toMap(publications);
    result.keySet().removeAll(rejected);
    return withReferences(result.values(), minus(pendingPublicationIsbns, rejected));
  }

  /**
   * This author as requested by a client, applied over {@code current} (null for a new author):
   * references not in {@code current} are pending with the client's details; kept ones keep their
   * status and their stored details (publication-service's, not the client's to change). Pending
   * state in this object itself is ignored. The identity ({@code id}, {@code isni}) is not the
   * client's to set: it is kept from {@code current}.
   */
  public Author requestedOver(Author current) {
    Map<String, Publication> known = current == null ? Map.of() : toMap(current.publications);
    Set<String> stillPending = current == null ? Set.of() : current.pendingPublicationIsbns;
    Set<Publication> requested =
        publications.stream()
            .map(publication -> known.getOrDefault(publication.isbn(), publication))
            .collect(Collectors.toCollection(LinkedHashSet::new));
    Set<String> pending =
        publicationIsbns().stream()
            .filter(isbn -> !known.containsKey(isbn) || stillPending.contains(isbn))
            .collect(Collectors.toCollection(LinkedHashSet::new));
    return new Author(
        current == null ? null : current.id,
        current == null ? isni : current.isni,
        name,
        surname,
        email,
        requested,
        pending);
  }

  /**
   * {@link #publications} with those also in {@code updates} replaced by them (a publication
   * without details doesn't replace).
   */
  private Set<Publication> replaced(Collection<Publication> updates) {
    Map<String, Publication> byIsbn = toMap(updates);
    UnaryOperator<Publication> replace =
        publication -> merged(publication, byIsbn.get(publication.isbn()));
    return publications.stream().map(replace).collect(Collectors.toCollection(LinkedHashSet::new));
  }

  /**
   * {@code update} over {@code stored}: an update without details (only its ISBN, e.g. from a
   * message of an older version) keeps the stored details.
   */
  private static Publication merged(Publication stored, Publication update) {
    if (update == null) {
      return stored;
    }
    if (stored != null && update.title() == null) {
      return stored;
    }
    return update;
  }

  private Author withReferences(
      Collection<Publication> publications, Set<String> pendingPublicationIsbns) {
    return new Author(
        id, isni, name, surname, email, new LinkedHashSet<>(publications), pendingPublicationIsbns);
  }

  private static Map<String, Publication> toMap(Collection<Publication> publications) {
    Map<String, Publication> result = new LinkedHashMap<>();
    if (publications != null) {
      publications.forEach(publication -> result.putIfAbsent(publication.isbn(), publication));
    }
    return result;
  }

  private static Set<Publication> byIsbn(Collection<Publication> publications) {
    return Collections.unmodifiableSet(new LinkedHashSet<>(toMap(publications).values()));
  }

  private static Set<String> isbns(Collection<Publication> publications) {
    return publications.stream()
        .map(Publication::isbn)
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  private static Set<String> orderedCopy(Collection<String> values) {
    return values == null ? Set.of() : Collections.unmodifiableSet(new LinkedHashSet<>(values));
  }

  private static Set<String> minus(Set<String> set, Collection<String> values) {
    Set<String> result = new LinkedHashSet<>(set);
    result.removeAll(values);
    return result;
  }
}
