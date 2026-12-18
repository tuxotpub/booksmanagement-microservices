import { compactErrors, maxText, requiredText, type FieldErrors } from '../../../shared';
import { toApiDate, toAuthorRef, toIsoDate, type AuthorRef, type Publication } from '../data/publication';

/** Form model: the editable publication fields, all strings, and the referenced authors' ISNIs. */
export interface PublicationFormModel {
  /** True to create a publication; false to edit the one with [isbn]. Not editable. */
  isNew: boolean;
  title: string;
  /** Entered when creating; fixed afterwards. */
  isbn: string;
  description: string;
  /** `yyyy-MM-dd` as `<input type="date">` uses it, '' when not set. */
  releaseDate: string;
  type: string;
  authorIsnis: string[];
}

/** Validation; mirrors the publication table (VARCHAR(255), unique ISBN) plus a required title and ISBN. */
export function validatePublication(model: PublicationFormModel): FieldErrors<PublicationFormModel> {
  return compactErrors<PublicationFormModel>({
    isbn: requiredText('ISBN', model.isbn),
    title: requiredText('Title', model.title),
    description: maxText('Description', model.description),
    type: maxText('Type', model.type),
  });
}

/** From the API shape (fields may be null, date as dd.MM.yyyy) to the form model. */
export function toPublicationFormModel(publication: Publication): PublicationFormModel {
  return {
    isNew: publication.isbn === null,
    title: publication.title ?? '',
    isbn: publication.isbn ?? '',
    description: publication.description ?? '',
    releaseDate: toIsoDate(publication.releaseDate),
    type: publication.type ?? '',
    authorIsnis: (publication.authors ?? []).map((ref) => ref.isni),
  };
}

/**
 * Request body: blank optional fields become null; each reference with the details of [authors] (by ISNI), sent
 * without status (response only).
 */
export function toPublicationRequest(
  model: PublicationFormModel,
  authors: ReadonlyMap<string, AuthorRef> = new Map(),
): Publication {
  return {
    isbn: model.isbn.trim(),
    title: model.title.trim(),
    description: blankToNull(model.description),
    releaseDate: toApiDate(model.releaseDate),
    type: blankToNull(model.type),
    authors: [...new Set(model.authorIsnis)].map((isni) => toAuthorRef(isni, authors.get(isni))),
  };
}

function blankToNull(value: string): string | null {
  const trimmed = value.trim();
  return trimmed === '' ? null : trimmed;
}
