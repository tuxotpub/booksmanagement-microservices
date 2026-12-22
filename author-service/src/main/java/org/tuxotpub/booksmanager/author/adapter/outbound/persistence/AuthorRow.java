package org.tuxotpub.booksmanager.author.adapter.outbound.persistence;

/**
 * Projection of {@link AuthorEntity} without its references; the component names select the
 * columns.
 */
public record AuthorRow(Long id, String isni, String name, String surname, String email) {}
