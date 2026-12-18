import { API_URL, getPage, http, type Page, type PageRequest } from '../../../shared';
import type { Author } from './author';

/** Public catalog (reads). */
const AUTHORS_API = `${API_URL}/authors`;
/** Administration (create, edit, delete; librarians only). */
const AUTHORS_ADMIN_API = `${API_URL}/admin/authors`;

/** Query keys of author-service's data (TanStack Query): invalidate `authorKeys.all` after a change. */
export const authorKeys = {
  all: ['authors'] as const,
  page: (request: PageRequest) => ['authors', 'page', request] as const,
  one: (isni: string) => ['authors', 'one', isni] as const,
};

/** HTTP access to author-service (relative URLs: same origin as the UI). Authors are addressed by ISNI. */
export const authorService = {
  /** One page of the authors, ordered by ISNI. */
  getAuthors(request: PageRequest): Promise<Page<Author>> {
    return getPage<Author>(AUTHORS_API, request);
  },

  getAuthor(isni: string): Promise<Author> {
    return http.get<Author>(`${AUTHORS_API}/${encodeURIComponent(isni)}`);
  },

  /** Creates an author (with a new ISNI); new publication references start PENDING. */
  createAuthor(author: Author): Promise<Author> {
    return http.post<Author>(AUTHORS_ADMIN_API, author);
  },

  /** Updates the author with the ISNI of [author] (the ISNI itself cannot change). */
  updateAuthor(author: Author): Promise<Author> {
    return http.put<Author>(AUTHORS_ADMIN_API, author);
  },

  deleteAuthor(isni: string): Promise<boolean> {
    return http.delete<boolean>(`${AUTHORS_ADMIN_API}/${encodeURIComponent(isni)}`);
  },
};
