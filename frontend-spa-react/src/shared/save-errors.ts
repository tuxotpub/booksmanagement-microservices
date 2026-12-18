import { HttpError } from './http';

/** Shown on the whole form when a save fails without a usable reason. */
export const SAVE_FAILED_MESSAGE = 'Could not save. Please try again.';

/** Shown when the access token was rejected (401): the session ended. */
export const SIGNED_OUT_MESSAGE = 'You are no longer signed in. Please sign in again.';

/** Shown when the aggregate was deleted meanwhile (404). */
export const GONE_MESSAGE = 'It no longer exists; it may have been deleted meanwhile.';

/**
 * The form-level message of a failed save.
 *
 * The backend answers errors with an RFC 9457 problem whose `detail` is written for the client. It is shown for a
 * rejected request (400), a forbidden one (403) and a conflict (409, e.g. a duplicate ISNI/ISBN); 401 means the
 * session ended; 404 means the aggregate is gone; anything else (5xx, network) gets a generic message.
 */
export function saveErrorMessage(err: unknown): string {
  if (err instanceof HttpError) {
    if (err.status === 401) {
      return SIGNED_OUT_MESSAGE;
    }
    if (err.status === 404) {
      return GONE_MESSAGE;
    }
    const detail: unknown = (err.body as { detail?: unknown } | undefined)?.detail;
    if ([400, 403, 409].includes(err.status) && typeof detail === 'string' && detail.trim() !== '') {
      return `The server rejected the data: ${detail}`;
    }
  }
  return SAVE_FAILED_MESSAGE;
}
