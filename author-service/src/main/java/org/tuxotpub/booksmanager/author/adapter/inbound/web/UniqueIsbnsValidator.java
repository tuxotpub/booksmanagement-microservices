package org.tuxotpub.booksmanager.author.adapter.inbound.web;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Validates {@link UniqueIsbns}. */
public class UniqueIsbnsValidator
    implements ConstraintValidator<UniqueIsbns, List<PublicationRefDto>> {

  @Override
  public boolean isValid(
      List<PublicationRefDto> publications, ConstraintValidatorContext context) {
    if (publications == null) {
      return true;
    }
    Set<String> seen = new HashSet<>();
    return publications.stream()
        .filter(Objects::nonNull)
        .map(PublicationRefDto::isbn)
        .filter(isbn -> isbn != null && !isbn.isBlank())
        .map(String::trim)
        .allMatch(seen::add);
  }
}
