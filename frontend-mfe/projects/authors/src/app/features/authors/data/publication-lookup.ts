import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';

import { API_URL, getAllPages } from '@bm/shared';
import { PublicationRef } from './author';

/** A publication an author can reference: its ISBN, a label and its details (sent with a new reference). */
export interface PublicationOption {
  isbn: string;
  label: string;
  publication: PublicationRef;
}

/** Only the fields of publication-service's `PublicationDto` this micro-frontend reads. */
interface PublicationSummary {
  isbn: string;
  title: string | null;
  description: string | null;
  releaseDate: string | null;
  type: string | null;
}

/**
 * Read-only view of publication-service, to offer its publications (with their details) in the author form. The form
 * must keep working with the author's own references when it fails.
 */
@Injectable({ providedIn: 'root' })
export class PublicationLookup {

  private readonly http = inject(HttpClient);

  /** All of them (the list endpoint is paged). */
  getPublications(): Observable<PublicationOption[]> {
    return getAllPages<PublicationSummary>(this.http, `${API_URL}/books`).pipe(
      map(publications => publications.map(p => ({
        isbn: p.isbn,
        label: publicationLabel(p.isbn, p.title),
        publication: { isbn: p.isbn, title: p.title, description: p.description, releaseDate: p.releaseDate, type: p.type }
      })))
    );
  }
}

/** The title, or a placeholder naming the ISBN when the title is unknown. */
export function publicationLabel(isbn: string, title?: string | null): string {
  return title ? title : `Publication ${isbn}`;
}
