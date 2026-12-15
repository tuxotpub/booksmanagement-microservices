import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { API_URL, Page, PageRequest, getPage } from '../../../shared';
import { Author } from './author';

/** Public catalog (reads). */
const AUTHORS_API = `${API_URL}/authors`;
/** Administration (create, edit, delete; librarians only). */
const AUTHORS_ADMIN_API = `${API_URL}/admin/authors`;

/** HTTP access to author-service (relative URLs: same origin as the UI). Authors are addressed by ISNI. */
@Injectable({ providedIn: 'root' })
export class AuthorService {

  private readonly http = inject(HttpClient);

  /** One page of the authors, ordered by ISNI. */
  getAuthors(request: PageRequest): Observable<Page<Author>> {
    return getPage<Author>(this.http, AUTHORS_API, request);
  }

  getAuthor(isni: string): Observable<Author> {
    return this.http.get<Author>(`${AUTHORS_API}/${encodeURIComponent(isni)}`);
  }

  /** Creates an author (with a new ISNI); new publication references start PENDING. */
  createAuthor(author: Author): Observable<Author> {
    return this.http.post<Author>(AUTHORS_ADMIN_API, author);
  }

  /** Updates the author with the ISNI of [author] (the ISNI itself cannot change). */
  updateAuthor(author: Author): Observable<Author> {
    return this.http.put<Author>(AUTHORS_ADMIN_API, author);
  }

  deleteAuthor(isni: string): Observable<boolean> {
    return this.http.delete<boolean>(`${AUTHORS_ADMIN_API}/${encodeURIComponent(isni)}`);
  }
}
