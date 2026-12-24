package org.tuxotpub.booksmanager.publication.adapter.inbound.web

import jakarta.validation.Constraint
import jakarta.validation.ConstraintValidator
import jakarta.validation.ConstraintValidatorContext
import jakarta.validation.Payload
import kotlin.reflect.KClass

/**
 * The referenced authors have different ISNIs, compared as they are stored (trimmed), whatever their other details.
 * Missing lists and ISNIs are valid (`@NotBlank` reports them).
 */
@MustBeDocumented
@Constraint(validatedBy = [UniqueIsnisValidator::class])
@Target(AnnotationTarget.FIELD)
@Retention(AnnotationRetention.RUNTIME)
annotation class UniqueIsnis(
    val message: String = "must not contain the same ISNI twice",
    val groups: Array<KClass<*>> = [],
    val payload: Array<KClass<out Payload>> = []
)

/** Validates [UniqueIsnis]. */
class UniqueIsnisValidator : ConstraintValidator<UniqueIsnis, List<AuthorRefDto?>> {
    override fun isValid(
        authors: List<AuthorRefDto?>?,
        context: ConstraintValidatorContext
    ): Boolean {
        val isnis = authors.orEmpty().mapNotNull { it?.isni?.trim() }.filter { it.isNotEmpty() }
        return isnis.distinct().size == isnis.size
    }
}
