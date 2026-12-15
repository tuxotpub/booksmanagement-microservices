import { email, maxLength, pattern, required, schema } from '@angular/forms/signals';

import { MAX_LENGTH, NOT_BLANK } from '../../../shared';
import { Author, PublicationRef, toPublicationRef } from '../data/author';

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
export const authorSchema = schema<AuthorFormModel>(path => {
  required(path.isni, { message: 'ISNI is required' });
  pattern(path.isni, NOT_BLANK, { message: 'ISNI is required' });
  maxLength(path.isni, MAX_LENGTH, { message: `ISNI must be at most ${MAX_LENGTH} characters` });
  required(path.name, { message: 'Name is required' });
  pattern(path.name, NOT_BLANK, { message: 'Name is required' });
  maxLength(path.name, MAX_LENGTH, { message: `Name must be at most ${MAX_LENGTH} characters` });
  required(path.surname, { message: 'Surname is required' });
  pattern(path.surname, NOT_BLANK, { message: 'Surname is required' });
  maxLength(path.surname, MAX_LENGTH, { message: `Surname must be at most ${MAX_LENGTH} characters` });
  required(path.email, { message: 'Email is required' });
  pattern(path.email, NOT_BLANK, { message: 'Email is required' });
  email(path.email, { message: 'Enter a valid email address' });
  maxLength(path.email, MAX_LENGTH, { message: `Email must be at most ${MAX_LENGTH} characters` });
});

/** From the API shape (fields may be null) to the form model. */
export function toAuthorFormModel(author: Author): AuthorFormModel {
  return {
    isNew: author.isni === null,
    isni: author.isni ?? '',
    name: author.name ?? '',
    surname: author.surname ?? '',
    email: author.email ?? '',
    publicationIsbns: (author.publications ?? []).map(ref => ref.isbn)
  };
}

/**
 * Request body: the text fields trimmed; each reference with the details of [publications] (by ISBN), sent without
 * status (response only).
 */
export function toAuthorRequest(model: AuthorFormModel, publications: ReadonlyMap<string, PublicationRef> = new Map()): Author {
  return {
    isni: model.isni.trim(),
    name: model.name.trim(),
    surname: model.surname.trim(),
    email: model.email.trim(),
    publications: [...new Set(model.publicationIsbns)].map(isbn => toPublicationRef(isbn, publications.get(isbn)))
  };
}
