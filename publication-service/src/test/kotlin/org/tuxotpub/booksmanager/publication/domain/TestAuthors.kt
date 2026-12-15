package org.tuxotpub.booksmanager.publication.domain

/** Test data: the author [isni] with details derived from it. */
fun author(isni: String) = Author(isni, "name $isni", "surname $isni", "$isni@test.com")

/** [author] of each ISNI, order kept. */
fun authors(vararg isnis: String): Set<Author> = isnis.mapTo(LinkedHashSet()) { author(it) }
