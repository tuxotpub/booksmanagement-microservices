import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';

import { LIBRARIAN, mockFetch, pageOf, renderApp } from './test/render';

describe('App', () => {
  beforeEach(() => mockFetch({ 'GET /api/authors': { body: pageOf([]) } }));

  it('shows the home page and redirects unknown paths to it', async () => {
    renderApp('/nowhere');
    expect(await screen.findByRole('heading', { name: 'Books Manager' })).toBeInTheDocument();
  });

  it('navigates with the toolbar', async () => {
    renderApp('/');
    await userEvent.click(await screen.findByRole('link', { name: 'Authors' }));
    expect(await screen.findByRole('heading', { name: 'Authors' })).toBeInTheDocument();
  });

  it('shows sign-in when signed out, the user and sign-out when signed in', async () => {
    const { unmount } = renderApp('/');
    expect(await screen.findByRole('button', { name: 'Sign in' })).toBeInTheDocument();
    unmount();

    renderApp('/', LIBRARIAN);
    expect(await screen.findByText('Lena Librarian')).toBeInTheDocument();
    expect(screen.getByText('Librarian')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Sign out' })).toBeInTheDocument();
  });
});
