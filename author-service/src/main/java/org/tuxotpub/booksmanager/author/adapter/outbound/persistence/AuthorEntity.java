package org.tuxotpub.booksmanager.author.adapter.outbound.persistence;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.validation.constraints.Size;
import java.util.LinkedHashSet;
import java.util.Set;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.NaturalId;
import org.hibernate.envers.Audited;
import org.springframework.data.domain.DomainEvents;
import org.tuxotpub.booksmanager.common.entities.BaseEntity;

/**
 * JPA mapping of an author (table {@code bm.author}); only used inside the persistence adapter. The
 * Bean Validation constraints are checked by Hibernate before every insert/update: a last line of
 * defence behind the DTO validation (and the only one for writes that don't come through the REST
 * API).
 */
@Getter
@Setter
@Entity
@Audited
@Table(name = "author")
public class AuthorEntity extends BaseEntity<Long> {

  /** Column length of the text columns ({@code varchar(255)}). */
  static final int MAX_LENGTH = 255;

  /**
   * ISNI: the author's public key, set on creation; the entity id stays internal. Required by the
   * domain (use cases).
   */
  @NaturalId
  @Column(length = MAX_LENGTH, nullable = false, unique = true)
  @Size(max = MAX_LENGTH)
  private String isni;

  /**
   * {@code name}, {@code surname} and {@code email} are required by the domain (use cases); the
   * columns are NOT NULL.
   */
  @Column(length = MAX_LENGTH, nullable = false)
  @Size(max = MAX_LENGTH)
  private String name;

  @Column(length = MAX_LENGTH, nullable = false)
  @Size(max = MAX_LENGTH)
  private String surname;

  @Column(length = MAX_LENGTH, nullable = false, unique = true)
  @Size(max = MAX_LENGTH)
  private String email;

  @OneToMany(mappedBy = "author", cascade = CascadeType.ALL, orphanRemoval = true)
  @OrderBy("publicationIsbn")
  private Set<AuthorPublicationEntity> publications = new LinkedHashSet<>();

  /** Published by Spring Data when the repository saves or deletes this entity. */
  @DomainEvents
  AuthorChanged changed() {
    return new AuthorChanged(isni);
  }
}
