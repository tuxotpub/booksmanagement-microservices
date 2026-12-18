import { screen } from '@testing-library/react';

import { LIBRARIAN, READER, mockFetch, pageOf, renderApp } from '../test/render';
import { canEdit } from './auth';

describe('canEdit', () => {
  it('lets librarians edit only', () => {
    expect(canEdit(LIBRARIAN)).toBe(true);
    expect(canEdit(READER)).toBe(false);
    expect(canEdit(null)).toBe(false);
  });
});

describe('LibrarianOnly', () => {
  beforeEach(() => mockFetch({ 'GET /api/authors': { body: pageOf([]) }, 'GET /api/books': { body: pageOf([]) } }));

  it('sends a signed-out user to the login', async () => {
    const { login } = renderApp('/authors/new');
    await vi.waitFor(() => expect(login).toHaveBeenCalled());
    expect(screen.queryByRole('heading', { name: 'New author' })).not.toBeInTheDocument();
  });

  it('sends a reader to the list', async () => {
    renderApp('/publications/new', READER);
    expect(await screen.findByRole('heading', { name: 'Publications' })).toBeInTheDocument();
  });

  it('lets a librarian in', async () => {
    renderApp('/authors/new', LIBRARIAN);
    expect(await screen.findByRole('heading', { name: 'New author' })).toBeInTheDocument();
  });
});
