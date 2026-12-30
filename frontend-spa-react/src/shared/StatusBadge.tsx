import { referenceStatusHint, type ReferenceStatus } from './reference-status';

/** The saga state of a reference as a small badge (`.status` in styles.css), with its explanation as tooltip. */
export function ReferenceStatusBadge({ status }: { status: ReferenceStatus }) {
  return (
    <span className={`status status-${status.toLowerCase()}`} title={referenceStatusHint(status)}>
      {status.toLowerCase()}
    </span>
  );
}

/** The number of references in a saga state in a list row ("n pending", "n rejected"); nothing for 0. */
export function StatusCountBadge({ status, count }: { status: ReferenceStatus; count: number }) {
  const name = status.toLowerCase();
  return count ? (
    <span className={`status status-${name}`}>
      {count} {name}
    </span>
  ) : null;
}
