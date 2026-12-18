import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';

import { LIBRARIAN, mockFetch, pageOf, renderApp } from '../../../test/render';

const ADA = { isni: 'A', name: 'Ada', surname: 'Lovelace', email: 'ada@example.org', publications: [] };
const BOOK = { isbn: '1', title: 'Notes', description: null, releaseDate: '01.02.1843', type: null, authors: [] };

describe('PublicationForm', () => {
  it('creates a publication with its authors and shows it', async () => {
    const calls = mockFetch({
      'GET /api/authors': { body: pageOf([ADA]) },
      'POST /api/admin/books': (call) => ({ status: 201, body: call.body }),
      'GET /api/books/1': { body: BOOK },
    });
    renderApp('/publications/new', LIBRARIAN);

    await userEvent.type(await screen.findByRole('textbox', { name: 'Title' }), 'Notes');
    await userEvent.type(screen.getByRole('textbox', { name: 'ISBN' }), '1');
    await userEvent.type(screen.getByLabelText('Release date'), '1843-02-01');
    await userEvent.click(screen.getByRole('combobox', { name: 'Authors' }));
    await userEvent.click(await screen.findByRole('option', { name: 'Ada Lovelace' }));
    await userEvent.keyboard('{Escape}');
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));

    expect(await screen.findByRole('heading', { name: 'Notes' })).toBeInTheDocument();
    expect(calls.find((call) => call.method === 'POST')!.body).toEqual({
      isbn: '1',
      title: 'Notes',
      description: null,
      releaseDate: '01.02.1843',
      type: null,
      authors: [{ isni: 'A', name: 'Ada', surname: 'Lovelace', email: 'ada@example.org' }],
    });
  });

  it('edits a publication: ISBN fixed, unknown references stay selectable', async () => {
    const calls = mockFetch({
      'GET /api/books/1': {
        body: { ...BOOK, authors: [{ isni: 'Z', name: null, surname: null, email: null, status: 'PENDING' }] },
      },
      'GET /api/authors': { body: pageOf([ADA]) },
      'PUT /api/admin/books': { status: 500 },
    });
    renderApp('/publications/1/edit', LIBRARIAN);

    expect(await screen.findByRole('textbox', { name: 'ISBN' })).toBeDisabled();
    expect(screen.getByRole('combobox', { name: 'Authors' })).toHaveTextContent('Author Z');
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Could not save. Please try again.');
    expect(calls.find((call) => call.method === 'PUT')!.body).toMatchObject({
      isbn: '1',
      authors: [{ isni: 'Z', name: 'Z', surname: 'Z', email: 'Z' }],
    });
  });
});
