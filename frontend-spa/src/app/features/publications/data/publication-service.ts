import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { API_URL, Page, PageRequest, getPage } from '../../../shared';
import { Publication } from './publication';

/** Public catalog (reads). */
const PUBLICATIONS_API = `${API_URL}/books`;
/** Administration (create, edit, delete; librarians only). */
const PUBLICATIONS_ADMIN_API = `${API_URL}/admin/books`;

/** HTTP access to publication-service (relative URLs: same origin as the UI). Publications are addressed by ISBN. */
@Injectable({ providedIn: 'root' })
export class PublicationService {

  private readonly http = inject(HttpClient);

  /** One page of the publications, ordered by ISBN. */
  getPublications(request: PageRequest): Observable<Page<Publication>> {
    return getPage<Publication>(this.http, PUBLICATIONS_API, request);
  }

  getPublication(isbn: string): Observable<Publication> {
    return this.http.get<Publication>(`${PUBLICATIONS_API}/${encodeURIComponent(isbn)}`);
  }

  /** Creates a publication (with a new ISBN); new author references start PENDING. */
  createPublication(publication: Publication): Observable<Publication> {
    return this.http.post<Publication>(PUBLICATIONS_ADMIN_API, publication);
  }

  /** Updates the publication with the ISBN of [publication] (the ISBN itself cannot change). */
  updatePublication(publication: Publication): Observable<Publication> {
    return this.http.put<Publication>(PUBLICATIONS_ADMIN_API, publication);
  }

  deletePublication(isbn: string): Observable<boolean> {
    return this.http.delete<boolean>(`${PUBLICATIONS_ADMIN_API}/${encodeURIComponent(isbn)}`);
  }
}
