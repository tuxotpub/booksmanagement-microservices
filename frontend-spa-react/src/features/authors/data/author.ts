import { AUTHORS_ROUTE, appPath, type ReferenceStatus } from '../../../shared';

/**
 * A publication of publication-service referenced by an author (`publications[]` of the author API): its ISBN and a
 * copy of its details. The API requires the title on input; for a kept reference it ignores the details (it keeps
 * publication-service's), for a new one it takes them until publication-service confirms the link. Null details:
 * a reference stored before the copy existed.
 */
export interface PublicationRef {
  isbn: string;
  title: string | null;
  description?: string | null;
  /** `dd.MM.yyyy`, as the API formats it. */
  releaseDate?: string | null;
  type?: string | null;
  /** Response only (the backend ignores it on input). */
  status?: ReferenceStatus | null;
}

/** JSON shape of `/api/authors` (author-service `AuthorDto`). The author is identified by its ISNI. */
export interface Author {
  /** ISNI in compact form; null for an author not saved yet. Cannot be changed once saved. */
  isni: string | null;
  name: string | null;
  surname: string | null;
  email: string | null;
  /** Null or empty: no publications. */
  publications: PublicationRef[] | null;
}

/** URL of an author's page (or a sub-page, e.g. `edit`), or of the author list. */
export function authorLink(isni?: string | null, ...rest: string[]): string {
  return isni == null ? appPath(AUTHORS_ROUTE) : appPath(AUTHORS_ROUTE, isni, ...rest);
}

/**
 * The request form of a reference to [isbn] with the details of [known] (without status); the title falls back to the
 * ISBN, as the API requires one (it only matters for a new reference, and new ones come with their details).
 */
export function toPublicationRef(isbn: string, known?: PublicationRef | null): PublicationRef {
  return {
    isbn,
    title: known?.title || isbn,
    description: known?.description ?? null,
    releaseDate: known?.releaseDate ?? null,
    type: known?.type ?? null,
  };
}

/** "name surname", for display. */
export function authorName(author: Pick<Author, 'name' | 'surname'>): string {
  return [author.name, author.surname].filter((part) => !!part).join(' ');
}

export function blankAuthor(): Author {
  return { isni: null, name: '', surname: '', email: '', publications: [] };
}
