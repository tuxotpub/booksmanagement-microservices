import { referenceStatusHint, type ReferenceStatus } from './reference-status';

/** The saga state of a reference as a small badge (`.status` in styles.css), with its explanation as tooltip. */
export function ReferenceStatusBadge({ status }: { status: ReferenceStatus }) {
  return (
    <span className={`status status-${status.toLowerCase()}`} title={referenceStatusHint(status)}>
      {status.toLowerCase()}
    </span>
  );
}

/** "n pending" in a list row. */
export function PendingBadge({ count }: { count: number }) {
  return count ? <span className="status status-pending">{count} pending</span> : null;
}
