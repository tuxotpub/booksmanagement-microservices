package org.tuxotpub.booksmanager.publication.adapter.outbound.persistence

import java.time.LocalDate
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.repository.Repository
import org.tuxotpub.booksmanager.publication.domain.ReferenceStatus

/**
 * Spring Data repository of the publications. Queries are derived from the method names and read projections
 * ([PublicationRow]: only the mapped columns, nothing managed); entities are loaded by id only, to be changed or deleted.
 * A projection can't hold the reference collection (the join would repeat the row per reference), so the references
 * of all rows read are fetched with one more query ([PublicationAuthorJpaRepository]). That also keeps paging in the database.
 */
interface PublicationJpaRepository : JpaRepository<PublicationEntity, Long> {

    fun findAllBy(pageable: Pageable): Page<PublicationRow>

    fun findByIsbn(isbn: String): PublicationRow?

    /**
     * The publications with a reference to the author [isni] in another state than [status] (both conditions apply to
     * the same reference). A publication has at most one per ISNI (unique constraint), so none is repeated.
     */
    fun findByAuthorsAuthorIsniAndAuthorsStatusNot(
        isni: String,
        status: ReferenceStatus,
        pageable: Pageable
    ): Page<PublicationRow>
}

/** Spring Data repository of the author references of the publications; read-only, they are written through [PublicationEntity]. */
interface PublicationAuthorJpaRepository : Repository<PublicationAuthorEntity, Long> {

    fun findByPublicationIdInOrderByAuthorIsni(
        publicationIds: Collection<Long>
    ): List<PublicationAuthorRow>
}

/** Projection of [PublicationEntity] without its references; the property names select the columns. */
data class PublicationRow(
    val id: Long,
    val isbn: String,
    val title: String?,
    val description: String?,
    val releaseDate: LocalDate?,
    val type: String?
)

/** Projection of [PublicationAuthorEntity]; `publicationId` is the path `publication.id`. */
data class PublicationAuthorRow(
    val publicationId: Long,
    val authorIsni: String,
    val name: String?,
    val surname: String?,
    val email: String?,
    val status: ReferenceStatus
)
