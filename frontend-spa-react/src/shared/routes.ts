/**
 * Where each feature is mounted. Pages link to their own feature and to the other one with absolute URLs
 * built from these (`/authors/000000012146438X`, `/publications/978-3-16-148410-0`).
 */
export const AUTHORS_ROUTE = 'authors';
export const PUBLICATIONS_ROUTE = 'publications';

/** An absolute app URL from path segments; each segment is URL-encoded (`['authors', isni, 'edit']`). */
export function appPath(...segments: string[]): string {
  return '/' + segments.map(encodeURIComponent).join('/');
}
