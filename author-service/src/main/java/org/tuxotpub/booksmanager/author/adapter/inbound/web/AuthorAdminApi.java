package org.tuxotpub.booksmanager.author.adapter.inbound.web;

import static org.tuxotpub.booksmanager.author.config.OpenApiConfig.BEARER_JWT;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * Contract of the librarians' author administration, implemented by {@link AuthorAdminController}.
 * The interface holds everything that defines the HTTP API: paths, binding, validation
 * ({@code @Valid} and constraints: Bean Validation forbids them on overriding parameters, so they
 * belong here only) and the OpenAPI description.
 */
@Tag(name = "Author administration", description = "Create, edit and delete authors (librarians)")
@SecurityRequirement(name = BEARER_JWT)
@RequestMapping(AuthorAdminApi.PATH)
public interface AuthorAdminApi {

  /**
   * Base path of the administration (librarians only), also used by {@code config/SecurityConfig}
   * and {@code config/OpenApiConfig}. Separate from {@link AuthorCatalogApi#PATH}, so that the
   * gateway and the security filter chain can tell changes from reads by URL alone.
   */
  String PATH = "/api/admin/authors";

  /** Creates an author. */
  @Operation(
      summary = "Create an author",
      description =
          "The ISNI is required and must not be used yet. New publication references are PENDING"
              + " until the publication service confirms or rejects them.")
  @PostMapping
  AuthorDto save(@Valid @RequestBody AuthorDto author);

  /** Updates the author with the ISNI of the body. */
  @Operation(
      summary = "Update an author",
      description = "The author is the one with the ISNI of the body (an ISNI cannot change).")
  @PutMapping
  AuthorDto update(@Valid @RequestBody AuthorDto author);

  /** Deletes an author. */
  @Operation(summary = "Delete an author")
  @DeleteMapping("{isni}")
  Boolean deleteByIsni(@PathVariable @NotBlank @Size(max = AuthorDto.MAX_LENGTH) String isni);
}
