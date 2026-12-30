package org.tuxotpub.booksmanager.publication.adapter.outbound.persistence

import jakarta.persistence.CascadeType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.OneToMany
import jakarta.persistence.OrderBy
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.time.LocalDate
import org.hibernate.annotations.NaturalId
import org.hibernate.envers.Audited
import org.springframework.data.domain.DomainEvents
import org.tuxotpub.booksmanager.common.entities.BaseEntity
import org.tuxotpub.booksmanager.publication.domain.AuthorReference
import org.tuxotpub.booksmanager.publication.domain.ReferenceStatus

/** Column length of the text columns (`varchar(255)`). */
private const val MAX_LENGTH = 255

/**
 * JPA mapping of a publication (table `bm.publication`); only used inside the persistence adapter. The Bean
 * Validation constraints are checked by Hibernate before every insert/update: a last line of defence behind the DTO
 * validation (and the only one for writes that don't come through the REST API).
 */
@Entity
@Audited
@Table(name = "publication")
class PublicationEntity : BaseEntity<Long>() {

    /** The publication's public key, set on creation; the entity id stays internal. Required by the domain (use cases). */
    @NaturalId
    @Column(length = MAX_LENGTH, nullable = false, unique = true)
    @field:Size(max = MAX_LENGTH)
    var isbn: String? = null

    /** Required by the domain (use cases); the mapping marks the column NOT NULL. */
    @Column(length = MAX_LENGTH, nullable = false)
    @field:Size(max = MAX_LENGTH)
    var title: String? = null

    @Column(length = MAX_LENGTH)
    @field:Size(max = MAX_LENGTH)
    var description: String? = null

    @Column(name = "release_date")
    var releaseDate: LocalDate? = null

    @Column(length = MAX_LENGTH)
    @field:Size(max = MAX_LENGTH)
    var type: String? = null

    @OneToMany(mappedBy = "publication", cascade = [CascadeType.ALL], orphanRemoval = true)
    @OrderBy("authorIsni")
    var authors: MutableSet<PublicationAuthorEntity> = LinkedHashSet()

    /** Published by Spring Data when the repository saves or deletes this entity. */
    @DomainEvents
    fun changed() = PublicationChanged(checkNotNull(isbn))
}

/**
 * Many side of publication (1) -> (n) author references (table `bm.publication_author`): the author's ISNI, a copy of
 * its details and the saga status.
 */
@Entity
@Audited
@Table(
    name = "publication_author",
    uniqueConstraints = [UniqueConstraint(columnNames = ["publication_id", "author_isni"])]
)
class PublicationAuthorEntity() {

    constructor(
        publication: PublicationEntity,
        authorIsni: String,
        status: ReferenceStatus
    ) : this() {
        this.publication = publication
        this.authorIsni = authorIsni
        this.status = status
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "publication_id", nullable = false)
    var publication: PublicationEntity? = null

    /** ISNI of the referenced author of author-service. */
    @Column(name = "author_isni", nullable = false, length = MAX_LENGTH)
    @field:NotBlank
    @field:Size(max = MAX_LENGTH)
    var authorIsni: String? = null

    /*
     * Copy of the author's details (author-service owns them). Nullable: rows stored before the copy existed have
     * none.
     */
    @Column(name = "name", length = MAX_LENGTH)
    @field:Size(max = MAX_LENGTH)
    var name: String? = null

    @Column(name = "surname", length = MAX_LENGTH)
    @field:Size(max = MAX_LENGTH)
    var surname: String? = null

    @Column(name = "email", length = MAX_LENGTH)
    @field:Size(max = MAX_LENGTH)
    var email: String? = null

    /** Saga state: PENDING until author-service confirmed or rejected the link. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    var status: ReferenceStatus = ReferenceStatus.CONFIRMED

    /** Copies the details of [author] (the ISNI is the row's key and stays). */
    fun setDetails(author: AuthorReference) {
        name = author.name
        surname = author.surname
        email = author.email
    }
}
