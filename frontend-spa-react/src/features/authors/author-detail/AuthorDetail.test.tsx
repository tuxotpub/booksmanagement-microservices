import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';

import { LIBRARIAN, mockFetch, pageOf, renderApp } from '../../../test/render';

const ADA = {
  isni: '0001',
  name: 'Ada',
  surname: 'Lovelace',
  email: 'ada@example.org',
  publications: [{ isbn: '978/1', title: 'Notes', releaseDate: '01.02.1843', status: 'PENDING' }],
};

describe('AuthorDetail', () => {
  it('shows the author and its publications with their saga state', async () => {
    let author = ADA;
    const calls = mockFetch({ 'GET /api/authors/0001': () => ({ body: author }) });
    renderApp('/authors/0001');

    expect(await screen.findByRole('heading', { name: 'Ada Lovelace' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Notes' })).toHaveAttribute('href', '/publications/978%2F1');
    expect(screen.getByText('pending')).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Edit' })).not.toBeInTheDocument();

    author = { ...ADA, publications: [{ ...ADA.publications[0]!, status: 'CONFIRMED' }] };
    await userEvent.click(screen.getByRole('button', { name: 'Refresh' }));

    expect(await screen.findByText('confirmed')).toBeInTheDocument();
    expect(calls).toHaveLength(2);
  });

  it('shows a rejected publication without a link to its page', async () => {
    const rejected = { ...ADA, publications: [{ ...ADA.publications[0]!, status: 'REJECTED' }] };
    mockFetch({ 'GET /api/authors/0001': { body: rejected } });
    renderApp('/authors/0001');

    expect(await screen.findByText('rejected')).toHaveClass('status-rejected');
    expect(screen.getByText('Notes')).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Notes' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Refresh' })).not.toBeInTheDocument();
  });

  it('says that an unknown author does not exist', async () => {
    mockFetch({});
    renderApp('/authors/nobody');
    expect(await screen.findByText('Author nobody does not exist.')).toBeInTheDocument();
  });

  it('deletes the author and goes to the list (librarians)', async () => {
    mockFetch({
      'GET /api/authors/0001': { body: ADA },
      'DELETE /api/admin/authors/0001': { body: true },
      'GET /api/authors': { body: pageOf([]) },
    });
    renderApp('/authors/0001', LIBRARIAN);

    await userEvent.click(await screen.findByRole('button', { name: 'Delete' }));

    expect(await screen.findByRole('heading', { name: 'Authors' })).toBeInTheDocument();
  });
});
