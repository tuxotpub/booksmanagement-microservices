import { EMAIL, compactErrors, requiredText, type FieldErrors } from '../../../shared';
import { toPublicationRef, type Author, type PublicationRef } from '../data/author';

/** Form model: the editable author fields, all strings, and the referenced publications' ISBNs. */
export interface AuthorFormModel {
  /** True to create an author; false to edit the one with [isni]. Not editable. */
  isNew: boolean;
  /** Entered when creating; fixed afterwards. */
  isni: string;
  name: string;
  surname: string;
  email: string;
  publicationIsbns: string[];
}

/** Validation; mirrors the API: every field required and not blank, at most 255 characters (VARCHAR(255)). */
export function validateAuthor(model: AuthorFormModel): FieldErrors<AuthorFormModel> {
  return compactErrors<AuthorFormModel>({
    isni: requiredText('ISNI', model.isni),
    name: requiredText('Name', model.name),
    surname: requiredText('Surname', model.surname),
    email:
      requiredText('Email', model.email) ??
      (EMAIL.test(model.email.trim()) ? undefined : 'Enter a valid email address'),
  });
}

/** From the API shape (fields may be null) to the form model. */
export function toAuthorFormModel(author: Author): AuthorFormModel {
  return {
    isNew: author.isni === null,
    isni: author.isni ?? '',
    name: author.name ?? '',
    surname: author.surname ?? '',
    email: author.email ?? '',
    publicationIsbns: (author.publications ?? []).map((ref) => ref.isbn),
  };
}

/**
 * Request body: the text fields trimmed; each reference with the details of [publications] (by ISBN), sent without
 * status (response only).
 */
export function toAuthorRequest(
  model: AuthorFormModel,
  publications: ReadonlyMap<string, PublicationRef> = new Map(),
): Author {
  return {
    isni: model.isni.trim(),
    name: model.name.trim(),
    surname: model.surname.trim(),
    email: model.email.trim(),
    publications: [...new Set(model.publicationIsbns)].map((isbn) => toPublicationRef(isbn, publications.get(isbn))),
  };
}
