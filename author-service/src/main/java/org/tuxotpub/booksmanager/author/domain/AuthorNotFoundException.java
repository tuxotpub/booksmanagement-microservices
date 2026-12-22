package org.tuxotpub.booksmanager.author.domain;

/** No author with this key (404). The message is written for the client. */
public class AuthorNotFoundException extends RuntimeException {

  /** Creates the exception with a client-safe message. */
  public AuthorNotFoundException(String message) {
    super(message);
  }

  /** No author has this ISNI. */
  public static AuthorNotFoundException byIsni(String isni) {
    return new AuthorNotFoundException("Author with ISNI " + isni + " not found");
  }

  /** No author has this email. */
  public static AuthorNotFoundException byEmail(String email) {
    return new AuthorNotFoundException("Author with email " + email + " not found");
  }
}
