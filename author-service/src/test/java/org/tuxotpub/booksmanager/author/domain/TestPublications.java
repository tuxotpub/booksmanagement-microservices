package org.tuxotpub.booksmanager.author.domain;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Collectors;

/** Test data: copies of publications with details derived from their ISBN. */
public final class TestPublications {

    private TestPublications() {
    }

    /** The publication {@code isbn} with the title {@code "title " + isbn}. */
    public static Publication publication(String isbn) {
        return new Publication(isbn, "title " + isbn, "description " + isbn, LocalDate.of(2020, 1, 2), "book");
    }

    /** {@link #publication} of each ISBN, order kept. */
    public static Set<Publication> publications(String... isbns) {
        return Arrays.stream(isbns).map(TestPublications::publication).collect(Collectors.toCollection(LinkedHashSet::new));
    }
}
