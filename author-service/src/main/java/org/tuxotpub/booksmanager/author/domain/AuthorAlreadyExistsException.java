package org.tuxotpub.booksmanager.author.domain;

/** An author with this ISNI already exists (409). The message is written for the client. */
public class AuthorAlreadyExistsException extends RuntimeException {

    public AuthorAlreadyExistsException(String isni) {
        super("An author with ISNI " + isni + " already exists.");
    }
}
