---
name: add-list-endpoint
description: Add a new paged list endpoint (page/size/sort → PageDto) to author-service or publication-service following the shared paging conventions. Use when an endpoint must return a list of DTOs.
argument-hint: "<service> <GET path> <filter>"
---

# Add a paged list endpoint

Arguments: $ARGUMENTS

1. **Api interface** (`*CatalogApi` for public reads): the `@GetMapping`, `@RequestParam(defaultValue = "0") @Min(0) @Max(PageDto.MAX_PAGE) page`,
   `@RequestParam(defaultValue = "${PageDto.DEFAULT_SIZE}") @Min(1) @Max(PageDto.MAX_SIZE) size`, optional `sort` with
   `@Pattern(regexp = <SORT constant>, message = SortParameter.MESSAGE)`, plus `@Operation`/`@Tag`. Copy an existing
   list method's annotations exactly. The controller overrides it with **plain parameters**, no annotations.
2. **Controller**: `val query = PageQuery(page, size, SortParameter.parse(sort))`, then
   `PageDto.of(useCase.findX(..., query), query) { it.toDto() }`
   (Java: the mapper bean's `toDto`).
3. **Query use case + service**: a new method on `*QueryUseCase` (reads only) taking `PageQuery`, returning `PageResult<Aggregate>`.
4. **Repository port + adapter**: a derived Spring Data finder returning `Page<…Row>` (no `@Query`/`@EntityGraph`, never
   the reference collection). Convert the `PageQuery` to a `Pageable` like the existing finders do (sort property → entity
   property, nulls last, always append the public key + id). Then `withReferences(rows)` loads the references in one query.
5. **Mirror** the endpoint in the other service if it is symmetric (skill `mirror-change`).
6. **Tests**: `*ControllerTest` (mapping, 400 for page/size/sort out of range), `*ControllerTestIT` (paging over HTTP,
   public access), persistence/service tests for ordering and stable pages.
7. **Gateway**: a new path prefix outside `/api/authors`/`/api/books` needs Traefik routers (compose labels **and** the chart's HTTPRoute: `services.instances.*.apiPaths`).
8. **Frontends**: if the UI uses it, add it to the `data/` code of all three frontends. Lookups load all pages.
