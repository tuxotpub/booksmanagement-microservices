import { API_URL, getPage, http, type Page, type PageRequest } from '../../../shared';
import type { Publication } from './publication';

/** Public catalog (reads). */
const PUBLICATIONS_API = `${API_URL}/books`;
/** Administration (create, edit, delete; librarians only). */
const PUBLICATIONS_ADMIN_API = `${API_URL}/admin/books`;

/** Query keys of publication-service's data (TanStack Query): invalidate `publicationKeys.all` after a change. */
export const publicationKeys = {
  all: ['publications'] as const,
  page: (request: PageRequest) => ['publications', 'page', request] as const,
  one: (isbn: string) => ['publications', 'one', isbn] as const,
};

/** HTTP access to publication-service (relative URLs: same origin as the UI). Publications are addressed by ISBN. */
export const publicationService = {
  /** One page of the publications, ordered by ISBN. */
  getPublications(request: PageRequest): Promise<Page<Publication>> {
    return getPage<Publication>(PUBLICATIONS_API, request);
  },

  getPublication(isbn: string): Promise<Publication> {
    return http.get<Publication>(`${PUBLICATIONS_API}/${encodeURIComponent(isbn)}`);
  },

  /** Creates a publication (with a new ISBN); new author references start PENDING. */
  createPublication(publication: Publication): Promise<Publication> {
    return http.post<Publication>(PUBLICATIONS_ADMIN_API, publication);
  },

  /** Updates the publication with the ISBN of [publication] (the ISBN itself cannot change). */
  updatePublication(publication: Publication): Promise<Publication> {
    return http.put<Publication>(PUBLICATIONS_ADMIN_API, publication);
  },

  deletePublication(isbn: string): Promise<boolean> {
    return http.delete<boolean>(`${PUBLICATIONS_ADMIN_API}/${encodeURIComponent(isbn)}`);
  },
};
