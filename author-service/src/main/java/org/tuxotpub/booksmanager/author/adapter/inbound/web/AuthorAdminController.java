package org.tuxotpub.booksmanager.author.adapter.inbound.web;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RestController;
import org.tuxotpub.booksmanager.author.application.port.inbound.AuthorCommandUseCase;
import org.tuxotpub.booksmanager.author.domain.Isni;

/**
 * Inbound REST adapter for librarians: managing every author ({@code config/SecurityConfig} admits
 * librarians only). Mappings, validation and OpenAPI description are in {@link AuthorAdminApi}.
 */
@RestController
@RequiredArgsConstructor
public class AuthorAdminController implements AuthorAdminApi {

  private final AuthorCommandUseCase authorCommands;
  private final AuthorDtoMapper mapper;

  @Override
  public AuthorDto save(AuthorDto author) {
    return mapper.toDto(authorCommands.save(mapper.toDomain(author)));
  }

  @Override
  public AuthorDto update(AuthorDto author) {
    return mapper.toDto(authorCommands.update(mapper.toDomain(author)));
  }

  @Override
  public Boolean deleteByIsni(String isni) {
    authorCommands.deleteByIsni(new Isni(isni.trim()));
    return true;
  }
}
