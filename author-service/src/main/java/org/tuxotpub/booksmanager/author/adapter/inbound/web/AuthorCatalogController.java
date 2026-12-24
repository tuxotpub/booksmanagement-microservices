package org.tuxotpub.booksmanager.author.adapter.inbound.web;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RestController;
import org.tuxotpub.booksmanager.author.application.port.inbound.AuthorQueryUseCase;
import org.tuxotpub.booksmanager.author.domain.Isni;
import org.tuxotpub.booksmanager.common.paging.PageQuery;
import org.tuxotpub.booksmanager.common.web.PageDto;
import org.tuxotpub.booksmanager.common.web.SortParameter;

/**
 * Inbound REST adapter for everyone, signed in or not: browsing the authors (read only). Mappings,
 * validation and OpenAPI description are in {@link AuthorCatalogApi}. Changes are in {@link
 * AuthorAdminController} (librarians).
 */
@RestController
@RequiredArgsConstructor
public class AuthorCatalogController implements AuthorCatalogApi {

  private final AuthorQueryUseCase authorQueries;
  private final AuthorDtoMapper mapper;

  @Override
  public PageDto<AuthorDto> findAll(int page, int size, String sort) {
    PageQuery query = new PageQuery(page, size, SortParameter.parse(sort));
    return PageDto.of(authorQueries.findAll(query), query, mapper::toDto);
  }

  @Override
  public AuthorDto findByIsni(String isni) {
    return mapper.toDto(authorQueries.findByIsni(new Isni(isni.trim())));
  }

  @Override
  public AuthorDto findByEmail(String email) {
    return mapper.toDto(authorQueries.findByEmail(email.trim()));
  }
}
