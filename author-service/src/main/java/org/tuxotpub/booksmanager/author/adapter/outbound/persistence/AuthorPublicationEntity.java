package org.tuxotpub.booksmanager.author.adapter.outbound.persistence;

import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.envers.Audited;
import org.tuxotpub.booksmanager.author.domain.Publication;
import org.tuxotpub.booksmanager.author.domain.ReferenceStatus;

/**
 * Many side of author (1) -> (n) publication references (table {@code bm.author_publication}): the publication's ISBN,
 * a copy of its details and the saga status.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Audited
@Table(
        name = "author_publication",
        uniqueConstraints = @UniqueConstraint(columnNames = {"author_id", "publication_isbn"}))
public class AuthorPublicationEntity {

    public AuthorPublicationEntity(AuthorEntity author, String publicationIsbn, ReferenceStatus status) {
        this.author = author;
        this.publicationIsbn = publicationIsbn;
        this.status = status;
    }

    /** Copies the details of {@code publication} (the ISBN is the row's key and stays). */
    public void setDetails(Publication publication) {
        this.title = publication.title();
        this.description = publication.description();
        this.releaseDate = publication.releaseDate();
        this.type = publication.type();
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "author_id", nullable = false)
    private AuthorEntity author;

    /** ISBN of the referenced publication of publication-service. */
    @Column(name = "publication_isbn", nullable = false, length = AuthorEntity.MAX_LENGTH)
    @NotBlank
    @Size(max = AuthorEntity.MAX_LENGTH)
    private String publicationIsbn;

    /*
     * Copy of the publication's details (publication-service owns them). Nullable: rows stored before the copy existed
     * have none.
     */
    @Column(name = "title", length = AuthorEntity.MAX_LENGTH)
    @Size(max = AuthorEntity.MAX_LENGTH)
    private String title;

    @Column(name = "description", length = AuthorEntity.MAX_LENGTH)
    @Size(max = AuthorEntity.MAX_LENGTH)
    private String description;

    @Column(name = "release_date")
    private LocalDate releaseDate;

    @Column(name = "type", length = AuthorEntity.MAX_LENGTH)
    @Size(max = AuthorEntity.MAX_LENGTH)
    private String type;

    /** Saga state: PENDING until publication-service confirmed the link. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private ReferenceStatus status = ReferenceStatus.CONFIRMED;
}
