import { toPublicationFormModel, toPublicationRequest, validatePublication } from './publication-form-model';

describe('publication form model', () => {
  it('maps the API shape to the form and back (blank optional fields become null)', () => {
    const model = toPublicationFormModel({
      isbn: '1',
      title: 'Notes',
      description: null,
      releaseDate: '01.02.1843',
      type: null,
      authors: [{ isni: 'A', name: 'Ada', surname: 'L', email: 'a@b', status: 'CONFIRMED' }],
    });
    expect(model).toEqual({
      isNew: false,
      isbn: '1',
      title: 'Notes',
      description: '',
      releaseDate: '1843-02-01',
      type: '',
      authorIsnis: ['A'],
    });
    expect(toPublicationRequest({ ...model, title: ' Notes ', type: '  ' })).toEqual({
      isbn: '1',
      title: 'Notes',
      description: null,
      releaseDate: '01.02.1843',
      type: null,
      authors: [{ isni: 'A', name: 'A', surname: 'A', email: 'A' }],
    });
  });

  it('requires ISBN and title and limits the texts to 255 characters', () => {
    const blank = toPublicationFormModel({
      isbn: null,
      title: '',
      description: '',
      releaseDate: null,
      type: '',
      authors: [],
    });
    expect(validatePublication({ ...blank, description: 'x'.repeat(256) })).toEqual({
      isbn: 'ISBN is required',
      title: 'Title is required',
      description: 'Description must be at most 255 characters',
    });
  });
});
