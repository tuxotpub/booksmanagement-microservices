import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';

import { LIBRARIAN, mockFetch, pageOf, renderApp } from '../../../test/render';

const ADA = {
  isni: '0001',
  name: 'Ada',
  surname: 'Lovelace',
  email: 'ada@example.org',
  publications: [
    { isbn: '1', title: 'Notes', status: 'CONFIRMED' },
    { isbn: '2', title: 'Other', status: 'PENDING' },
    { isbn: '3', title: 'Unknown', status: 'REJECTED' },
  ],
};

describe('AuthorList', () => {
  it('shows a page of authors, read-only for visitors', async () => {
    const calls = mockFetch({ 'GET /api/authors': { body: pageOf([ADA]) } });
    renderApp('/authors');

    const row = (await screen.findByRole('link', { name: 'Ada' })).closest('tr')!;
    expect(within(row).getByText('0001')).toBeInTheDocument();
    expect(within(row).getByText('1 pending')).toBeInTheDocument();
    expect(within(row).getByText('1 rejected')).toBeInTheDocument();
    expect(within(row).getByRole('link', { name: 'View' })).toHaveAttribute('href', '/authors/0001');
    expect(screen.queryByRole('link', { name: 'New author' })).not.toBeInTheDocument();
    expect(within(row).queryByRole('button', { name: 'Delete' })).not.toBeInTheDocument();
    expect(calls[0]!.search).toBe('?page=0&size=20');
  });

  it('deletes an author and reloads the page (librarians)', async () => {
    let authors = [ADA];
    const calls = mockFetch({
      'GET /api/authors': () => ({ body: pageOf(authors) }),
      'DELETE /api/admin/authors/0001': () => {
        authors = [];
        return { body: true };
      },
    });
    renderApp('/authors', LIBRARIAN);

    expect(await screen.findByRole('link', { name: 'New author' })).toHaveAttribute('href', '/authors/new');
    await userEvent.click(await screen.findByRole('button', { name: 'Delete' }));

    expect(await screen.findByText('No authors yet.')).toBeInTheDocument();
    expect(calls.map((call) => call.method)).toEqual(['GET', 'DELETE', 'GET']);
  });

  it('says when loading or deleting failed', async () => {
    mockFetch({ 'GET /api/authors': { body: pageOf([ADA]) }, 'DELETE /api/admin/authors/0001': { status: 500 } });
    renderApp('/authors', LIBRARIAN);

    await userEvent.click(await screen.findByRole('button', { name: 'Delete' }));

    expect(await screen.findByText('Author 0001 could not be deleted.')).toBeInTheDocument();
  });
});
