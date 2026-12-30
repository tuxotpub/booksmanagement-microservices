/**
 * State of a reference to an aggregate of the other service (saga): PENDING until the other service
 * answers, then CONFIRMED, or REJECTED if it does not know the referenced aggregate.
 */
export type ReferenceStatus = 'PENDING' | 'CONFIRMED' | 'REJECTED';

const HINTS: Record<ReferenceStatus, string> = {
  PENDING: 'Waiting for the other service to confirm the link; it is rejected if the target does not exist.',
  CONFIRMED: 'Confirmed by the other service.',
  REJECTED: 'Rejected by the other service: it does not know the target.',
};

/** Tooltip explaining a reference status. */
export function referenceStatusHint(status: ReferenceStatus | null | undefined): string {
  return HINTS[status ?? 'CONFIRMED'];
}
