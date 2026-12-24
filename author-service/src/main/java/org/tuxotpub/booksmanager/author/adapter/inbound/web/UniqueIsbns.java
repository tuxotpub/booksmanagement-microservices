package org.tuxotpub.booksmanager.author.adapter.inbound.web;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The referenced publications have different ISBNs, compared as they are stored (trimmed), whatever
 * their other details. Missing lists, entries and ISBNs are valid ({@code @NotBlank} reports them).
 */
@Documented
@Constraint(validatedBy = UniqueIsbnsValidator.class)
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface UniqueIsbns {

  /** The error message (sent to the client). */
  String message() default "must not contain the same ISBN twice";

  /** The validation groups. */
  Class<?>[] groups() default {};

  /** The payload (unused). */
  Class<? extends Payload>[] payload() default {};
}
