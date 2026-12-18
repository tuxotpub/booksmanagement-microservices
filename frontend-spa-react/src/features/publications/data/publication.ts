import { PUBLICATIONS_ROUTE, appPath, type ReferenceStatus } from '../../../shared';

/**
 * An author of author-service referenced by a publication (`authors[]` of the publication API): its ISNI and a copy of
 * its details. The API requires name, surname and email on input; for a kept reference it ignores them (it keeps
 * author-service's), for a new one it takes them until author-service confirms the link. Null details: a reference
 * stored before the copy existed.
 */
export interface AuthorRef {
  isni: string;
  name: string | null;
  surname: string | null;
  email: string | null;
  /** Response only (the backend ignores it on input). */
  status?: ReferenceStatus | null;
}

/**
 * The request form of a reference to [isni] with the details of [known] (without status); missing details fall back
 * to the ISNI, as the API requires them (they only matter for a new reference, and new ones come with their details).
 */
export function toAuthorRef(isni: string, known?: AuthorRef | null): AuthorRef {
  return {
    isni,
    name: known?.name || isni,
    surname: known?.surname || isni,
    email: known?.email || isni,
  };
}

/** JSON shape of `/api/books` (publication-service `PublicationDto`). The publication is identified by its ISBN. */
export interface Publication {
  /** Null for a publication not saved yet. Cannot be changed once saved. */
  isbn: string | null;
  title: string | null;
  description: string | null;
  /** `dd.MM.yyyy`, as the API formats it. */
  releaseDate: string | null;
  type: string | null;
  /** Null or empty: no authors. */
  authors: AuthorRef[] | null;
}

/** URL of a publication's page (or a sub-page, e.g. `edit`), or of the publication list. */
export function publicationLink(isbn?: string | null, ...rest: string[]): string {
  return isbn == null ? appPath(PUBLICATIONS_ROUTE) : appPath(PUBLICATIONS_ROUTE, isbn, ...rest);
}

/** `dd.MM.yyyy` (API) → `yyyy-MM-dd` (`<input type="date">`); anything else → ''. */
export function toIsoDate(apiDate: string | null | undefined): string {
  const match = /^(\d{2})\.(\d{2})\.(\d{4})$/.exec(apiDate ?? '');
  return match ? `${match[3]}-${match[2]}-${match[1]}` : '';
}

/** `yyyy-MM-dd` (`<input type="date">`) → `dd.MM.yyyy` (API); '' or anything else → null. */
export function toApiDate(isoDate: string): string | null {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(isoDate);
  return match ? `${match[3]}.${match[2]}.${match[1]}` : null;
}

export function blankPublication(): Publication {
  return { isbn: null, title: '', description: '', releaseDate: null, type: '', authors: [] };
}
