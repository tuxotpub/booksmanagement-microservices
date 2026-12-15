package org.tuxotpub.booksmanager.e2e;

import java.util.List;
import java.util.Optional;

import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/**
 * The two REST APIs (through Traefik), to prepare and clean up test data and to check what the UI
 * stored. Called as a librarian (see {@link Keycloak#bearerToken()}). Mirrors the services' DTOs (JSON shape, authors keyed
 * by ISNI and publications by ISBN, {@code releaseDate} as {@code dd.MM.yyyy}).
 */
class BooksApi {

    /** A publication referenced by an author, with author-service's copy of its details. */
    record PublicationRef(String isbn, String title, String description, String releaseDate, String type, String status) {
    }

    record Author(String isni, String name, String surname, String email, List<PublicationRef> publications) {
    }

    /** An author referenced by a publication, with publication-service's copy of its details. */
    record AuthorRef(String isni, String name, String surname, String email, String status) {
    }

    record Publication(String isbn, String title, String description, String releaseDate,
                       String type, List<AuthorRef> authors) {
    }

    private final RestClient client;

    BooksApi(RestClient client) {
        this.client = client;
    }

    Author createAuthor(String isni, String name, String surname, String email) {
        return client.post().uri("/admin/authors")
                .body(new Author(isni, name, surname, email, List.of()))
                .retrieve().body(Author.class);
    }

    Author author(String isni) {
        return client.get().uri("/authors/{isni}", isni).retrieve().body(Author.class);
    }

    /** The author with this email, if any. */
    Optional<Author> authorByEmail(String email) {
        try {
            return Optional.ofNullable(client.get().uri("/authors/email/{email}", email).retrieve().body(Author.class));
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        }
    }

    Publication publication(String isbn) {
        return client.get().uri("/books/{isbn}", isbn).retrieve().body(Publication.class);
    }

    /** Deletes the author; already gone is fine (clean-up). */
    void deleteAuthor(String isni) {
        delete("/admin/authors/{isni}", isni);
    }

    /** Deletes the publication; already gone is fine (clean-up). */
    void deletePublication(String isbn) {
        delete("/admin/books/{isbn}", isbn);
    }

    /** A random ISNI in the range {@code 9…}, which the seed data doesn't use. */
    static String randomIsni() {
        return "9" + String.format("%015d", java.util.concurrent.ThreadLocalRandom.current().nextLong(1_000_000_000_000_000L));
    }

    private void delete(String uri, String key) {
        try {
            client.delete().uri(uri, key).retrieve().toBodilessEntity();
        } catch (HttpClientErrorException.NotFound ignored) {
            // nothing to clean up
        }
    }
}
