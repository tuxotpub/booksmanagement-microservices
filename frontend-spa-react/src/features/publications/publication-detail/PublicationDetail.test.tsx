import { screen } from '@testing-library/react';

import { LIBRARIAN, mockFetch, renderApp } from '../../../test/render';

const BOOK = {
  isbn: '1',
  title: 'Notes',
  description: 'On the engine',
  releaseDate: '01.02.1843',
  type: 'Paper',
  authors: [
    { isni: 'A', name: 'Ada', surname: 'Lovelace', email: 'a@b', status: 'CONFIRMED' },
    { isni: 'B', name: null, surname: null, email: null, status: 'PENDING' },
  ],
};

describe('PublicationDetail', () => {
  it('shows the publication and its authors with their saga state', async () => {
    mockFetch({ 'GET /api/books/1': { body: BOOK } });
    renderApp('/publications/1', LIBRARIAN);

    expect(await screen.findByRole('heading', { name: 'Notes' })).toBeInTheDocument();
    expect(screen.getByText('On the engine')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Ada Lovelace' })).toHaveAttribute('href', '/authors/A');
    expect(screen.getByRole('link', { name: 'Author B' })).toBeInTheDocument();
    expect(screen.getByText('pending')).toHaveAttribute('title', expect.stringContaining('Waiting'));
    expect(screen.getByRole('button', { name: 'Refresh' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Edit' })).toHaveAttribute('href', '/publications/1/edit');
  });

  it('shows a rejected author without a link to its page', async () => {
    const rejected = { ...BOOK, authors: [{ ...BOOK.authors[0]!, status: 'REJECTED' }] };
    mockFetch({ 'GET /api/books/1': { body: rejected } });
    renderApp('/publications/1');

    expect(await screen.findByText('rejected')).toHaveAttribute('title', expect.stringContaining('Rejected'));
    expect(screen.getByText('Ada Lovelace')).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Ada Lovelace' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Refresh' })).not.toBeInTheDocument();
  });

  it('distinguishes an unknown publication from a failed load', async () => {
    mockFetch({ 'GET /api/books/2': { status: 500 } });
    const { unmount } = renderApp('/publications/1');
    expect(await screen.findByText('Publication 1 does not exist.')).toBeInTheDocument();
    unmount();

    renderApp('/publications/2');
    expect(await screen.findByText('The publication could not be loaded.')).toBeInTheDocument();
  });
});
