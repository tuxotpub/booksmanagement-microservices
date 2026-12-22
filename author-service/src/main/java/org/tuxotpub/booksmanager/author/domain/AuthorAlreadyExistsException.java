package org.tuxotpub.booksmanager.author.domain;

/** An author with this ISNI already exists (409). The message is written for the client. */
public class AuthorAlreadyExistsException extends RuntimeException {

  /** Creates the exception for an ISNI that is already used. */
  public AuthorAlreadyExistsException(String isni) {
    super("An author with ISNI " + isni + " already exists.");
  }
}
