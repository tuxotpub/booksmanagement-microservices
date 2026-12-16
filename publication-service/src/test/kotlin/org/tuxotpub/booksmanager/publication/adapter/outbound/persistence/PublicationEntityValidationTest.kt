package org.tuxotpub.booksmanager.publication.adapter.outbound.persistence

import jakarta.validation.Validation
import jakarta.validation.Validator
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.tuxotpub.booksmanager.publication.adapter.outbound.messaging.OutboxEventEntity
import org.tuxotpub.booksmanager.publication.domain.ReferenceStatus

/** The Bean Validation constraints Hibernate checks before writing the entities. */
class PublicationEntityValidationTest {

    private companion object {
        private val factory = Validation.buildDefaultValidatorFactory()
        val validator: Validator = factory.validator

        @JvmStatic
        @AfterAll
        fun close() = factory.close()
    }

    private fun publication(
        isbn: String? = "isbn",
        title: String? = "title",
        description: String? = null,
        type: String? = null
    ) = PublicationEntity().apply {
        this.isbn = isbn
        this.title = title
        this.description = description
        this.type = type
    }

    private fun violations(bean: Any): List<String> = validator.validate(bean).map {
        it.propertyPath.toString()
    }

    @Test
    fun validPublication() {
        val publication = publication()
        publication.authors.add(
            PublicationAuthorEntity(publication, "isni", ReferenceStatus.PENDING)
        )
        assertThat(violations(publication)).isEmpty()
        assertThat(violations(publication.authors.first())).isEmpty()
    }

    @Test
    fun blankOrMissingFieldsAreNotCheckedHere() {
        // isbn, title: required by the domain (use cases)
        assertThat(violations(publication(isbn = " ", title = null))).isEmpty()
    }

    @Test
    fun fieldsLongerThanTheColumnAreInvalid() {
        val long = "x".repeat(256)
        assertThat(
            violations(publication(isbn = long, title = long, description = long, type = long))
        )
            .containsExactlyInAnyOrder("isbn", "title", "description", "type")
        val max = "x".repeat(255)
        assertThat(
            violations(publication(isbn = max, title = max, description = max, type = max))
        ).isEmpty()
    }

    @Test
    fun authorReferenceNeedsAnIsni() {
        assertThat(
            violations(PublicationAuthorEntity(publication(), " ", ReferenceStatus.PENDING))
        ).containsExactly("authorIsni")
        assertThat(
            violations(
                PublicationAuthorEntity(publication(), "x".repeat(256), ReferenceStatus.PENDING)
            )
        )
            .containsExactly("authorIsni")
    }

    @Test
    fun outboxRowNeedsAllColumns() {
        assertThat(violations(OutboxEventEntity("publication", "isbn", "type", "{}"))).isEmpty()
        assertThat(violations(OutboxEventEntity(" ", "", "x".repeat(256), "")))
            .containsExactlyInAnyOrder("aggregateType", "aggregateId", "type", "payload")
    }
}
