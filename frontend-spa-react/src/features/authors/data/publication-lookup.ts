import { API_URL, getAllPages } from '../../../shared';
import type { PublicationRef } from './author';

/** A publication an author can reference: its ISBN, a label and its details (sent with a new reference). */
export interface PublicationOption {
  isbn: string;
  label: string;
  publication: PublicationRef;
}

/** Only the fields of publication-service's `PublicationDto` this feature reads. */
interface PublicationSummary {
  isbn: string;
  title: string | null;
  description: string | null;
  releaseDate: string | null;
  type: string | null;
}

export const publicationLookupKey = ['authors', 'publication-lookup'] as const;

/**
 * Read-only view of publication-service, to offer its publications (with their details) in the author form. The form
 * must keep working with the author's own references when it fails. All of them (the list endpoint is paged).
 */
export async function getPublicationOptions(): Promise<PublicationOption[]> {
  const publications = await getAllPages<PublicationSummary>(`${API_URL}/books`);
  return publications.map((p) => ({
    isbn: p.isbn,
    label: publicationLabel(p.isbn, p.title),
    publication: { isbn: p.isbn, title: p.title, description: p.description, releaseDate: p.releaseDate, type: p.type },
  }));
}

/** The title, or a placeholder naming the ISBN when the title is unknown. */
export function publicationLabel(isbn: string, title?: string | null): string {
  return title ? title : `Publication ${isbn}`;
}
