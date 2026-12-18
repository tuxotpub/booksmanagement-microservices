import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';

import { LIBRARIAN, mockFetch, pageOf, renderApp } from '../../../test/render';

const BOOK = { isbn: '1', title: 'Notes', description: null, releaseDate: '01.02.1843', type: 'Paper' };
const ADA = { isni: '0001', name: 'Ada', surname: 'Lovelace', email: 'ada@example.org', publications: [] };

describe('AuthorForm', () => {
  it('creates an author with the chosen publications and shows it', async () => {
    const calls = mockFetch({
      'GET /api/books': { body: pageOf([BOOK]) },
      'POST /api/admin/authors': (call) => ({ status: 201, body: call.body }),
      'GET /api/authors/0001': { body: ADA },
    });
    renderApp('/authors/new', LIBRARIAN);

    await userEvent.type(await screen.findByRole('textbox', { name: 'ISNI' }), ' 0001 ');
    await userEvent.type(screen.getByRole('textbox', { name: 'Name' }), 'Ada');
    await userEvent.type(screen.getByRole('textbox', { name: 'Surname' }), 'Lovelace');
    await userEvent.type(screen.getByRole('textbox', { name: 'Email' }), 'ada@example.org');
    await userEvent.click(screen.getByRole('combobox', { name: 'Publications' }));
    await userEvent.click(await screen.findByRole('option', { name: 'Notes' }));
    await userEvent.keyboard('{Escape}');
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));

    expect(await screen.findByRole('heading', { name: 'Ada Lovelace' })).toBeInTheDocument();
    expect(calls.find((call) => call.method === 'POST')!.body).toEqual({
      isni: '0001',
      name: 'Ada',
      surname: 'Lovelace',
      email: 'ada@example.org',
      publications: [{ isbn: '1', title: 'Notes', description: null, releaseDate: '01.02.1843', type: 'Paper' }],
    });
  });

  it('does not submit an invalid form and shows why', async () => {
    const calls = mockFetch({ 'GET /api/books': { body: pageOf([]) } });
    renderApp('/authors/new', LIBRARIAN);

    await userEvent.click(await screen.findByRole('button', { name: 'Save' }));

    expect(screen.getByText('ISNI is required')).toBeInTheDocument();
    expect(screen.getByText('Email is required')).toBeInTheDocument();
    expect(calls.some((call) => call.method === 'POST')).toBe(false);
  });

  it('edits an author (ISNI fixed, PUT) and shows a rejected save', async () => {
    const calls = mockFetch({
      'GET /api/authors/0001': { body: ADA },
      'GET /api/books': { status: 500 },
      'PUT /api/admin/authors': { status: 409, body: { detail: 'Email already used' } },
    });
    renderApp('/authors/0001/edit', LIBRARIAN);

    expect(await screen.findByRole('textbox', { name: 'ISNI' })).toBeDisabled();
    expect(await screen.findByText(/publication list could not be loaded/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('The server rejected the data: Email already used');
    expect(calls.find((call) => call.method === 'PUT')!.body).toMatchObject({ isni: '0001', name: 'Ada' });
  });

  it('goes to the author page when the author cannot be loaded', async () => {
    mockFetch({});
    renderApp('/authors/gone/edit', LIBRARIAN);
    expect(await screen.findByText('Author gone does not exist.')).toBeInTheDocument();
  });
});
