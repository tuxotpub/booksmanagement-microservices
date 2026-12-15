package org.tuxotpub.booksmanager.author.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.tuxotpub.booksmanager.author.adapter.outbound.messaging.OutboxEventEntity;
import org.tuxotpub.booksmanager.author.domain.ReferenceStatus;

/** The Bean Validation constraints Hibernate checks before writing the entities. */
class AuthorEntityValidationTest {

    private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
    private static final Validator VALIDATOR = FACTORY.getValidator();

    @AfterAll
    static void close() {
        FACTORY.close();
    }

    private static AuthorEntity author(String isni, String name, String surname, String email) {
        AuthorEntity author = new AuthorEntity();
        author.setIsni(isni);
        author.setName(name);
        author.setSurname(surname);
        author.setEmail(email);
        return author;
    }

    private static AuthorEntity author() {
        return author("isni", "name", "surname", "e@x");
    }

    private static List<String> violations(Object bean) {
        return VALIDATOR.validate(bean).stream().map(it -> it.getPropertyPath().toString()).toList();
    }

    @Test
    void validAuthor() {
        AuthorEntity author = author();
        author.getPublications().add(new AuthorPublicationEntity(author, "isbn", ReferenceStatus.PENDING));
        assertThat(violations(author)).isEmpty();
        assertThat(violations(author.getPublications().iterator().next())).isEmpty();
    }

    @Test
    void blankOrMissingFieldsAreNotCheckedHere() {
        // isni, name, surname, email: required by the domain (use cases)
        assertThat(violations(author(" ", "", null, null))).isEmpty();
    }

    @Test
    void fieldsLongerThanTheColumnAreInvalid() {
        String tooLong = "x".repeat(256);
        assertThat(violations(author(tooLong, tooLong, tooLong, tooLong)))
                .containsExactlyInAnyOrder("isni", "name", "surname", "email");
        assertThat(violations(author("x".repeat(255), "name", "surname", "e@x"))).isEmpty();
    }

    @Test
    void publicationReferenceNeedsAnIsbn() {
        assertThat(violations(new AuthorPublicationEntity(author(), " ", ReferenceStatus.PENDING))).containsExactly("publicationIsbn");
        assertThat(violations(new AuthorPublicationEntity(author(), "x".repeat(256), ReferenceStatus.PENDING)))
                .containsExactly("publicationIsbn");
    }

    @Test
    void outboxRowNeedsAllColumns() {
        assertThat(violations(new OutboxEventEntity("author", "isni", "type", "{}"))).isEmpty();
        assertThat(violations(new OutboxEventEntity(" ", "", "x".repeat(256), "")))
                .containsExactlyInAnyOrder("aggregateType", "aggregateId", "type", "payload");
    }
}
