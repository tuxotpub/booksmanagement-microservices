package org.tuxotpub.booksmanager.publication.domain

import org.mockito.kotlin.argThat

/** Test data: a confirmed reference to the author [isni] with details derived from it. */
fun author(isni: String): AuthorReference =
    authorOf(isni, "name $isni", "surname $isni", "$isni@test.com")

/** Test data: a confirmed reference to the author [isni] with these details. */
fun authorOf(
    isni: String,
    name: String? = null,
    surname: String? = null,
    email: String? = null
): AuthorReference = AuthorReference(Isni(isni), name, surname, email, ReferenceStatus.CONFIRMED)

/** [author] of each ISNI, order kept. */
fun authors(vararg isnis: String): Set<AuthorReference> =
    isnis.mapTo(LinkedHashSet()) { author(it) }

/** The ISNIs as value objects, order kept. */
fun isnis(vararg isnis: String): Set<Isni> = isnis.mapTo(LinkedHashSet(), ::Isni)

/** An argument with the same state as [expected], not only the same ISNI. */
fun sameState(expected: AuthorReference): AuthorReference = argThat { hasSameStateAs(expected) }

/** An argument with exactly these references, compared by state, not only by ISNI. */
fun sameStates(vararg expected: AuthorReference): Set<AuthorReference> = argThat {
    size == expected.size && expected.all { any(it::hasSameStateAs) }
}
