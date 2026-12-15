// Tests of @bm/shared (projects/shared has no test target of its own; the unit-test builder only finds specs inside a project).

import { HttpErrorResponse } from '@angular/common/http';

import { GONE_MESSAGE, SAVE_FAILED_MESSAGE, SIGNED_OUT_MESSAGE, saveErrorMessage } from '@bm/shared';

describe('saveErrorMessage', () => {
  const httpError = (status: number, error: unknown = null) => new HttpErrorResponse({ status, error });

  it('should show the detail of a 400 problem', () => {
    expect(saveErrorMessage(httpError(400, { status: 400, title: 'Bad Request', detail: 'name: must not be blank' })))
      .toBe('The server rejected the data: name: must not be blank');
  });

  it('should show the detail of a 409 problem', () => {
    expect(saveErrorMessage(httpError(409, { status: 409, title: 'Conflict', detail: 'duplicate email' })))
      .toBe('The server rejected the data: duplicate email');
  });

  it('should show the detail of a 403 problem (not allowed)', () => {
    expect(saveErrorMessage(httpError(403, { status: 403, detail: 'Authors can only edit publications they are an author of.' })))
      .toBe('The server rejected the data: Authors can only edit publications they are an author of.');
  });

  it('should ask to sign in again on 401', () => {
    expect(saveErrorMessage(httpError(401, { detail: 'Authentication is required' }))).toBe(SIGNED_OUT_MESSAGE);
  });

  it('should say that the aggregate is gone on 404', () => {
    expect(saveErrorMessage(httpError(404))).toBe(GONE_MESSAGE);
  });

  it('should give a generic message otherwise', () => {
    expect(saveErrorMessage(httpError(400, { detail: ' ' }))).toBe(SAVE_FAILED_MESSAGE);
    expect(saveErrorMessage(httpError(500, { detail: 'boom' }))).toBe(SAVE_FAILED_MESSAGE);
    expect(saveErrorMessage(new Error('offline'))).toBe(SAVE_FAILED_MESSAGE);
  });
});
