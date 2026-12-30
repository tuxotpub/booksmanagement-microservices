package org.tuxotpub.booksmanager.publication.adapter.outbound.persistence

import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.tuxotpub.booksmanager.common.paging.PageQuery
import org.tuxotpub.booksmanager.common.paging.PageResult
import org.tuxotpub.booksmanager.common.paging.SortOrder
import org.tuxotpub.booksmanager.publication.application.port.outbound.PublicationRepositoryPort
import org.tuxotpub.booksmanager.publication.domain.Isbn
import org.tuxotpub.booksmanager.publication.domain.Isni
import org.tuxotpub.booksmanager.publication.domain.Publication
import org.tuxotpub.booksmanager.publication.domain.ReferenceStatus

/** Outbound adapter: implements [PublicationRepositoryPort] with JPA. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class PublicationPersistenceAdapter(
    private val jpaRepository: PublicationJpaRepository,
    private val referenceRepository: PublicationAuthorJpaRepository
) : PublicationRepositoryPort {

    override fun save(publication: Publication): Publication {
        val entity = publication.id
            ?.let { id ->
                jpaRepository.findById(id).orElseThrow {
                    IllegalStateException("Publication $id no longer exists")
                }
            }
            ?: PublicationEntity()
        return jpaRepository.save(entity.updateFrom(publication)).toDomain()
    }

    override fun findAll(query: PageQuery): PageResult<Publication> =
        page(jpaRepository.findAllBy(query.toPageable()))

    override fun findByIsbn(isbn: Isbn): Publication? = jpaRepository.findByIsbn(isbn.value)?.let {
        withReferences(listOf(it)).single()
    }

    override fun findByAuthorIsni(isni: Isni, query: PageQuery): PageResult<Publication> = page(
        jpaRepository.findByAuthorsAuthorIsniAndAuthorsStatusNot(
            isni.value,
            ReferenceStatus.REJECTED,
            query.toPageable()
        )
    )

    override fun deleteByIsbn(isbn: Isbn) {
        // the entity itself, not a derived deleteByIsbn: only then Spring Data publishes its events
        jpaRepository.findByIsbn(isbn.value)
            ?.let { jpaRepository.findByIdOrNull(it.id) }
            ?.let(jpaRepository::delete)
    }

    private fun page(rows: Page<PublicationRow>) = PageResult(
        withReferences(rows.content),
        rows.totalElements
    )

    /** The publications of [rows] (same order) with their references, which are read with a single query. */
    private fun withReferences(rows: List<PublicationRow>): List<Publication> {
        if (rows.isEmpty()) return emptyList()
        val references = referenceRepository.findByPublicationIdInOrderByAuthorIsni(
            rows.map {
                it.id
            }
        ).groupBy { it.publicationId }
        return rows.map { it.toDomain(references[it.id].orEmpty()) }
    }

    /**
     * The page of this query in its order, then by [ORDER]. The domain property names are the entity's (the web
     * adapter lets only those through); nulls last on H2 and PostgreSQL alike.
     */
    private fun PageQuery.toPageable() = PageRequest.of(
        page,
        size,
        Sort.by(
            sort.map {
                it.toOrder()
            }
        ).and(ORDER)
    )

    private fun SortOrder.toOrder() = Sort.Order(
        if (descending) Sort.Direction.DESC else Sort.Direction.ASC,
        property
    ).nullsLast()

    private companion object {
        /**
         * Last criteria of every list: by public key; the id decides between rows without one (legacy), so pages
         * neither overlap nor skip.
         */
        val ORDER: Sort = Sort.by("isbn", "id")
    }
}
