package org.tuxotpub.booksmanager.author.domain;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
import lombok.experimental.Accessors;

/**
 * Author aggregate (domain model, framework-free, immutable).
 *
 * <p>{@code id} is the technical (database) id and never leaves this service; clients and
 * publication-service know an author by its {@code isni} (ISNI, set on creation, immutable).
 *
 * <p>Publications are owned by publication-service; an author holds a {@link PublicationReference}
 * (ISBN, copy of the details, status) to each. A reference added by a client stays {@link
 * ReferenceStatus#PENDING} until publication-service confirms it (saga, which also replaces the
 * client's copy of the details by publication-service's); if publication-service rejects it, it
 * stays as {@link ReferenceStatus#REJECTED} until a client removes it or publication-service links
 * it after all.
 *
 * <p>An entity, not a value: two authors are equal if they have the same ISNI, whatever their other
 * state. Compare the state with {@link #hasSameStateAs}. Every change returns a new instance. Only
 * the builder creates one from outside ({@code Author.builder().isni(isni)….build()}).
 */
@Builder
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Getter
@Accessors(fluent = true)
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@ToString
public final class Author {

  /** The database id, null if not stored yet. */
  private final Long id;

  /** The public key, the only field compared by {@code equals}. */
  @EqualsAndHashCode.Include
  private final Isni isni;

  private final String name;
  private final String surname;
  private final String email;

  /** All references, whatever their status, one per ISBN; none by default. */
  @Builder.Default
  private final Set<PublicationReference> publications = Set.of();

  /** The ISBNs of the referenced publications, whatever their status (order kept). */
  public Set<Isbn> publicationIsbns() {
    return publications.stream()
        .map(PublicationReference::isbn)
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  /** Whether there is a pending or confirmed reference; a rejected one links nothing. */
  public boolean hasLinkedPublications() {
    return publications.stream().anyMatch(publication -> !publication.isRejected());
  }

  /** A copy with the given database id. */
  public Author withId(Long id) {
    return new Author(id, isni, name, surname, email, publications);
  }

  /**
   * Adds a confirmed reference, or confirms a pending or rejected one (publication-service linked
   * it); a known publication gets the details of {@code publication}. Idempotent.
   */
  public Author addPublication(PublicationReference publication) {
    Map<Isbn, PublicationReference> result = byIsbn(publications);
    PublicationReference stored = result.get(publication.isbn());
    PublicationReference updated = stored == null ? publication : stored.withDetailsOf(publication);
    result.put(publication.isbn(), updated.confirmed());
    return withPublications(result.values());
  }

  /** A copy without the reference to the given publication. */
  public Author removePublication(Isbn isbn) {
    return withPublications(
        publications.stream().filter(publication -> !publication.isbn().equals(isbn)).toList());
  }

  /**
   * Takes over publication-service's current details of a publication: replaces the copy if the
   * publication is referenced (its status is kept), otherwise changes nothing.
   */
  public Author refreshPublication(PublicationReference publication) {
    return withPublications(
        publications.stream()
            .map(stored -> stored.equals(publication) ? stored.withDetailsOf(publication) : stored)
            .toList());
  }

  /**
   * Saga confirmation: those of {@code confirmed} that are referenced become confirmed and get
   * their details (publication-service's own).
   */
  public Author confirmPublications(Collection<PublicationReference> confirmed) {
    Map<Isbn, PublicationReference> updates = byIsbn(confirmed);
    return withPublications(
        publications.stream()
            .map(stored -> {
              PublicationReference update = updates.get(stored.isbn());
              return update == null ? stored : stored.withDetailsOf(update).confirmed();
            })
            .toList());
  }

  /**
   * Saga compensation: those of {@code isbns} that are still pending become rejected; confirmed
   * ones stay confirmed.
   */
  public Author rejectPublications(Set<Isbn> isbns) {
    return withPublications(
        publications.stream()
            .map(stored ->
                stored.isPending() && isbns.contains(stored.isbn()) ? stored.rejected() : stored)
            .toList());
  }

  /**
   * This author as requested by a client, applied over the stored author {@code current}:
   * references not in {@code current} are pending with the client's details; kept ones keep their
   * status and their stored details (publication-service's, not the client's to change). The status
   * in this object itself is ignored. The identity ({@code id}, {@code isni}) is not the client's
   * to set: it is kept from {@code current}.
   */
  public Author requestedOver(Author current) {
    Map<Isbn, PublicationReference> known = byIsbn(current.publications);
    Set<PublicationReference> requested = publications.stream()
            .map(publication -> known.getOrDefault(publication.isbn(), publication.pending()))
            .collect(Collectors.toCollection(LinkedHashSet::new));
    return builder()
        .id(current.id)
        .isni(current.isni)
        .name(name)
        .surname(surname)
        .email(email)
        .publications(requested)
        .build();
  }

  /**
   * Whether all fields are equal, not only the ISNI, and the references have the same state (their
   * order is ignored).
   */
  public boolean hasSameStateAs(Author other) {
    return Objects.equals(id, other.id)
        && isni.equals(other.isni)
        && Objects.equals(name, other.name)
        && Objects.equals(surname, other.surname)
        && Objects.equals(email, other.email)
        && hasSamePublicationsAs(other);
  }

  /** Not {@code publications.equals}: that compares only the ISBNs. */
  private boolean hasSamePublicationsAs(Author other) {
    Map<Isbn, PublicationReference> others = byIsbn(other.publications);
    return publications.size() == others.size()
        && publications.stream()
            .allMatch(publication -> {
              PublicationReference match = others.get(publication.isbn());
              return match != null && publication.hasSameStateAs(match);
            });
  }

  private Author withPublications(Collection<PublicationReference> publications) {
    return new Author(id, isni, name, surname, email, new LinkedHashSet<>(publications));
  }

  private static Map<Isbn, PublicationReference> byIsbn(
      Collection<PublicationReference> publications) {
    Map<Isbn, PublicationReference> result = new LinkedHashMap<>();
    publications.forEach(publication -> result.putIfAbsent(publication.isbn(), publication));
    return result;
  }
}
