/**
 * Where the shell mounts each micro-frontend: the contract between the shell and the remotes. A remote
 * links to its own pages and to the other remote's pages with absolute URLs built from these
 * (`/authors/000000012146438X`, `/publications/978-3-16-148410-0`). Each remote's standalone dev app mounts its routes at the same path.
 */
export const AUTHORS_ROUTE = 'authors';
export const PUBLICATIONS_ROUTE = 'publications';
