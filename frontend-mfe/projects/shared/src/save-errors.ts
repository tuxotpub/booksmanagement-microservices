import { HttpErrorResponse } from '@angular/common/http';
import { FieldTree, ValidationError } from '@angular/forms/signals';

/** Shown on the whole form when a save fails without a usable reason. */
export const SAVE_FAILED_MESSAGE = 'Could not save. Please try again.';

/** Shown when the access token was rejected (401): the session ended. */
export const SIGNED_OUT_MESSAGE = 'You are no longer signed in. Please sign in again.';

/** Shown when the aggregate was deleted meanwhile (404). */
export const GONE_MESSAGE = 'It no longer exists; it may have been deleted meanwhile.';

/**
 * Turns a failed save into one form-level submission error, to return from a signal form's submit action.
 *
 * The backend answers errors with an RFC 9457 problem (`application/problem+json`:
 * `{ type, title, status, detail, instance, correlationId, errors? }`) whose `detail` is written for the client.
 * It is shown for a rejected request (400), a forbidden one (403, e.g. an author editing a publication that is not
 * theirs) and a conflict (409, e.g. a duplicate email/ISBN); 401 means the session ended; 404 means the aggregate
 * is gone; anything else (5xx, network) gets a generic message.
 *
 * @param err what the HTTP call threw
 * @param form the root of the submitted form
 */
export function saveErrors(err: unknown, form: FieldTree<unknown>): ValidationError.WithOptionalFieldTree[] {
  return [{ kind: 'server', message: saveErrorMessage(err), fieldTree: form }];
}

export function saveErrorMessage(err: unknown): string {
  if (err instanceof HttpErrorResponse) {
    if (err.status === 401) {
      return SIGNED_OUT_MESSAGE;
    }
    if (err.status === 404) {
      return GONE_MESSAGE;
    }
    const detail: unknown = err.error?.detail;
    if ([400, 403, 409].includes(err.status) && typeof detail === 'string' && detail.trim() !== '') {
      return `The server rejected the data: ${detail}`;
    }
  }
  return SAVE_FAILED_MESSAGE;
}
