import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';

import { PageErrorBoundary } from './PageErrorBoundary';

let crash = true;

function Page() {
  if (crash) {
    throw new Error('boom');
  }
  return <p>The page</p>;
}

describe('PageErrorBoundary', () => {
  beforeEach(() => {
    crash = true;
    // React logs caught errors; keep the test output clean
    vi.spyOn(console, 'error').mockImplementation(() => undefined);
  });

  it('shows an error instead of a crashing page, and the page again on "Try again"', async () => {
    render(
      <PageErrorBoundary resetKey="/authors">
        <Page />
      </PageErrorBoundary>,
    );
    expect(screen.getByRole('heading', { name: 'Something went wrong' })).toBeInTheDocument();
    expect(screen.getByRole('alert')).toHaveTextContent('This page could not be shown.');

    crash = false;
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }));

    expect(screen.getByText('The page')).toBeInTheDocument();
  });

  it('clears the error when the reset key (the path) changes', () => {
    const { rerender } = render(
      <PageErrorBoundary resetKey="/authors">
        <Page />
      </PageErrorBoundary>,
    );
    expect(screen.getByRole('alert')).toBeInTheDocument();

    crash = false;
    rerender(
      <PageErrorBoundary resetKey="/publications">
        <Page />
      </PageErrorBoundary>,
    );

    expect(screen.getByText('The page')).toBeInTheDocument();
  });
});
