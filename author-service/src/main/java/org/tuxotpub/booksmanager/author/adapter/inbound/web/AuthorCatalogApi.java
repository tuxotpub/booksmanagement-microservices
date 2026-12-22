package org.tuxotpub.booksmanager.author.adapter.inbound.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.tuxotpub.booksmanager.common.web.PageDto;
import org.tuxotpub.booksmanager.common.web.SortParameter;

/**
 * Contract of the public author catalog (read only), implemented by {@link
 * AuthorCatalogController}. The interface holds everything that defines the HTTP API: paths,
 * binding, validation constraints and the OpenAPI description; the controller only delegates to the
 * use case. Bean Validation forbids constraints on overriding parameters, so they belong here only.
 */
@Tag(
    name = "Author catalog",
    description = "Browse authors and their publication references (public)")
@RequestMapping(AuthorCatalogApi.PATH)
public interface AuthorCatalogApi {

  /**
   * Base path of the public catalog, also used by {@code config/OpenApiConfig}. Separate from
   * {@link AuthorAdminApi#PATH}, so that the gateway and the security filter chain can tell reads
   * from changes by URL alone.
   */
  String PATH = "/api/authors";

  /**
   * Values of the {@code sort} parameter: a sortable property of {@link AuthorDto}, optionally with
   * a direction.
   */
  String SORT = "(isni|name|surname|email)" + SortParameter.DIRECTION;

  /** One page of all authors. */
  @Operation(
      summary = "List all authors",
      description =
          "One page, ordered by `sort` (`isni`, `name`, `surname` or `email`, optionally followed"
              + " by `,asc` or `,desc`), then by ISNI; by ISNI only without `sort`.")
  @GetMapping
  PageDto<AuthorDto> findAll(
      @RequestParam(defaultValue = "0") @Min(0) @Max(PageDto.MAX_PAGE) int page,
      @RequestParam(defaultValue = "" + PageDto.DEFAULT_SIZE) @Min(1) @Max(PageDto.MAX_SIZE)
          int size,
      @RequestParam(required = false) @Pattern(regexp = SORT, message = SortParameter.MESSAGE)
          String sort);

  /** The author with the given ISNI. */
  @Operation(summary = "Get an author by ISNI")
  @GetMapping("{isni}")
  AuthorDto findByIsni(@PathVariable @NotBlank @Size(max = AuthorDto.MAX_LENGTH) String isni);

  /** The author with the given email. */
  @Operation(summary = "Get an author by email")
  @GetMapping("/email/{email}")
  AuthorDto findByEmail(@PathVariable @NotBlank @Size(max = AuthorDto.MAX_LENGTH) String email);
}
