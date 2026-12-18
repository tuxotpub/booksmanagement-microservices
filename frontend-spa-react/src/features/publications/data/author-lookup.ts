import { API_URL, getAllPages } from '../../../shared';
import type { AuthorRef } from './publication';

/** An author a publication can reference: its ISNI, a label and its details (sent with a new reference). */
export interface AuthorOption {
  isni: string;
  label: string;
  author: AuthorRef;
}

/** Only the fields of author-service's `AuthorDto` this feature reads. */
interface AuthorSummary {
  isni: string;
  name: string | null;
  surname: string | null;
  email: string | null;
}

export const authorLookupKey = ['publications', 'author-lookup'] as const;

/**
 * Read-only view of author-service, to offer its authors (with their details) in the publication form. The form must
 * keep working with the publication's own references when it fails. All of them (the list endpoint is paged).
 */
export async function getAuthorOptions(): Promise<AuthorOption[]> {
  const authors = await getAllPages<AuthorSummary>(`${API_URL}/authors`);
  return authors.map((a) => ({
    isni: a.isni,
    label: authorLabel(a.isni, fullName(a)),
    author: { isni: a.isni, name: a.name, surname: a.surname, email: a.email },
  }));
}

/** "name surname" of an author or a reference ('' if neither is known). */
export function fullName(author: Pick<AuthorRef, 'name' | 'surname'>): string {
  return [author.name, author.surname].filter((part) => !!part).join(' ');
}

/** The name, or a placeholder naming the ISNI when the name is unknown. */
export function authorLabel(isni: string, name?: string | null): string {
  return name ? name : `Author ${isni}`;
}
