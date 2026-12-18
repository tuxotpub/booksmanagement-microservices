import Button from '@mui/material/Button';
import { Component, type ReactNode } from 'react';

interface Props {
  /** A change (e.g. the URL path) clears a caught error: navigating away recovers from a crashed page. */
  readonly resetKey: unknown;
  readonly children: ReactNode;
}

interface State {
  readonly failed: boolean;
}

/**
 * Catches render errors of the routed page (and failed lazy chunks), so a crashing page doesn't blank the whole app:
 * the header stays usable. React itself logs the error (`onCaughtError`), so nothing is logged here.
 */
export class PageErrorBoundary extends Component<Props, State> {
  override state: State = { failed: false };

  static getDerivedStateFromError(): State {
    return { failed: true };
  }

  override componentDidUpdate(previous: Props) {
    if (this.state.failed && previous.resetKey !== this.props.resetKey) {
      this.setState({ failed: false });
    }
  }

  override render() {
    if (!this.state.failed) {
      return this.props.children;
    }
    return (
      <div className="page">
        <title>Error</title>
        <div className="page-header">
          <h1>Something went wrong</h1>
        </div>
        <p className="page-error error" role="alert">
          This page could not be shown.
        </p>
        <Button variant="outlined" type="button" onClick={() => this.setState({ failed: false })}>
          Try again
        </Button>
      </div>
    );
  }
}
