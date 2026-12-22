package org.tuxotpub.booksmanager.common.entities;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import java.io.Serializable;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.envers.Audited;

/** Database id and audit columns shared by the entities. */
@Getter
@Setter
@NoArgsConstructor
@Audited
@MappedSuperclass
public abstract class BaseEntity<I> implements Serializable {

  /** Creates an entity with the given database id. */
  protected BaseEntity(I id) {
    this.id = id;
  }

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "id", updatable = false, nullable = false)
  protected I id;

  @CreationTimestamp
  @Column(name = "created_on", updatable = false)
  @JsonIgnore
  private LocalDateTime createdOn;

  @JsonIgnore
  @Column(name = "created_by", updatable = false)
  private String createdBy;

  @JsonIgnore
  @UpdateTimestamp
  @Column(name = "updated_on")
  private LocalDateTime updatedOn;

  @JsonIgnore
  @Column(name = "updated_by")
  private String updatedBy;
}
