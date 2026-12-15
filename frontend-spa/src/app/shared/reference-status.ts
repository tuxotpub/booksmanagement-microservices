/**
 * State of a reference to an aggregate of the other service (saga): PENDING until the other service
 * confirmed that the referenced aggregate exists; unknown references are removed by the backend.
 */
export type ReferenceStatus = 'PENDING' | 'CONFIRMED';

/** Tooltip explaining a reference status. */
export function referenceStatusHint(status: ReferenceStatus | null | undefined): string {
  return status === 'PENDING'
    ? 'Waiting for the other service to confirm the link; it is removed if the target does not exist.'
    : 'Confirmed by the other service.';
}
