package org.tuxotpub.booksmanager.publication.domain

/**
 * The public key of a publication (value object): not blank, its format isn't checked. A type of its own, so
 * an ISBN and an ISNI can't be mixed up; the adapters convert it from and to the plain string.
 */
data class Isbn(val value: String) {
    init {
        require(value.isNotBlank()) { "Blank ISBN" }
    }

    /** The plain key (for messages and logs). */
    override fun toString(): String = value
}
