import { toAuthorFormModel, toAuthorRequest, validateAuthor } from './author-form-model';

const model = {
  isNew: true,
  isni: ' 0001 ',
  name: ' Ada ',
  surname: 'Lovelace',
  email: 'ada@example.org',
  publicationIsbns: ['1', '1', '2'],
};

describe('author form model', () => {
  it('maps the API shape to the form', () => {
    expect(
      toAuthorFormModel({ isni: 'X', name: null, surname: 'S', email: 'e', publications: [{ isbn: '1', title: 'T' }] }),
    ).toEqual({ isNew: false, isni: 'X', name: '', surname: 'S', email: 'e', publicationIsbns: ['1'] });
  });

  it('trims the fields and sends each reference once with its details, without status', () => {
    const known = new Map([['1', { isbn: '1', title: 'Book', releaseDate: '01.02.2020', status: 'PENDING' as const }]]);
    expect(toAuthorRequest(model, known)).toEqual({
      isni: '0001',
      name: 'Ada',
      surname: 'Lovelace',
      email: 'ada@example.org',
      publications: [
        { isbn: '1', title: 'Book', description: null, releaseDate: '01.02.2020', type: null },
        { isbn: '2', title: '2', description: null, releaseDate: null, type: null },
      ],
    });
  });

  it('requires every field, not blank, at most 255 characters, and a valid email', () => {
    expect(validateAuthor(model)).toEqual({});
    expect(validateAuthor({ ...model, isni: '  ', name: 'x'.repeat(256), surname: '', email: 'nope' })).toEqual({
      isni: 'ISNI is required',
      name: 'Name must be at most 255 characters',
      surname: 'Surname is required',
      email: 'Enter a valid email address',
    });
  });
});
