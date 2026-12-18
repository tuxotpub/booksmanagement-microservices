import { HttpError } from './http';
import { GONE_MESSAGE, SAVE_FAILED_MESSAGE, SIGNED_OUT_MESSAGE, saveErrorMessage } from './save-errors';

describe('saveErrorMessage', () => {
  it('shows the detail of a 400, 403 and 409', () => {
    for (const status of [400, 403, 409]) {
      expect(saveErrorMessage(new HttpError(status, { detail: 'ISBN already exists' }))).toBe(
        'The server rejected the data: ISBN already exists',
      );
    }
  });

  it('asks to sign in again on 401 and reports a 404 as gone', () => {
    expect(saveErrorMessage(new HttpError(401, undefined))).toBe(SIGNED_OUT_MESSAGE);
    expect(saveErrorMessage(new HttpError(404, { detail: 'x' }))).toBe(GONE_MESSAGE);
  });

  it('is generic for anything else', () => {
    expect(saveErrorMessage(new HttpError(500, { detail: 'stack trace' }))).toBe(SAVE_FAILED_MESSAGE);
    expect(saveErrorMessage(new HttpError(409, { detail: '  ' }))).toBe(SAVE_FAILED_MESSAGE);
    expect(saveErrorMessage(new TypeError('Failed to fetch'))).toBe(SAVE_FAILED_MESSAGE);
  });
});
