import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';

import { LIBRARIAN, mockFetch, renderApp } from '../../../test/render';

const BOOK = {
  isbn: '1',
  title: 'Notes',
  description: null,
  releaseDate: '01.02.1843',
  type: 'Paper',
  authors: [
    { isni: 'A', name: 'Ada', surname: 'L', email: 'a@b', status: 'PENDING' },
    { isni: 'B', name: 'Bob', surname: 'M', email: 'b@b', status: 'REJECTED' },
  ],
};

describe('PublicationList', () => {
  it('shows a page of publications and pages through them', async () => {
    const calls = mockFetch({
      'GET /api/books': (call) => {
        const page = Number(new URLSearchParams(call.search).get('page'));
        return {
          body: {
            content: [{ ...BOOK, isbn: `${page}`, title: `Book ${page}` }],
            page,
            size: 20,
            totalElements: 21,
            totalPages: 2,
          },
        };
      },
    });
    renderApp('/publications');

    const row = (await screen.findByRole('link', { name: 'Book 0' })).closest('tr')!;
    expect(within(row).getByText('01.02.1843')).toBeInTheDocument();
    expect(within(row).getByText('1 pending')).toBeInTheDocument();
    expect(within(row).getByText('1 rejected')).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'New publication' })).not.toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Go to next page' }));

    expect(await screen.findByRole('link', { name: 'Book 1' })).toBeInTheDocument();
    expect(calls.map((call) => call.search)).toEqual(['?page=0&size=20', '?page=1&size=20']);
  });

  it('offers create, edit and delete to librarians', async () => {
    mockFetch({
      'GET /api/books': { body: { content: [BOOK], page: 0, size: 20, totalElements: 1, totalPages: 1 } },
      'DELETE /api/admin/books/1': { status: 403 },
    });
    renderApp('/publications', LIBRARIAN);

    expect(await screen.findByRole('link', { name: 'New publication' })).toHaveAttribute('href', '/publications/new');
    expect(await screen.findByRole('link', { name: 'Edit' })).toHaveAttribute('href', '/publications/1/edit');
    await userEvent.click(screen.getByRole('button', { name: 'Delete' }));
    expect(await screen.findByText('Publication 1 could not be deleted.')).toBeInTheDocument();
  });

  it('says when the publications could not be loaded', async () => {
    mockFetch({ 'GET /api/books': { status: 503 } });
    renderApp('/publications');
    expect(await screen.findByText('The publications could not be loaded.')).toBeInTheDocument();
  });
});
