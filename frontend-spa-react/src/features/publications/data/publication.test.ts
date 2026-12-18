import { toApiDate, toAuthorRef, toIsoDate } from './publication';

describe('publication data', () => {
  it('converts dates between the API (dd.MM.yyyy) and the date input (yyyy-MM-dd)', () => {
    expect(toIsoDate('24.12.2020')).toBe('2020-12-24');
    expect(toIsoDate(null)).toBe('');
    expect(toIsoDate('2020-12-24')).toBe('');
    expect(toApiDate('2020-12-24')).toBe('24.12.2020');
    expect(toApiDate('')).toBeNull();
  });

  it('sends a reference with its known details, else the ISNI', () => {
    expect(toAuthorRef('X', { isni: 'X', name: 'Ada', surname: 'L', email: 'a@b', status: 'PENDING' })).toEqual({
      isni: 'X',
      name: 'Ada',
      surname: 'L',
      email: 'a@b',
    });
    expect(toAuthorRef('X')).toEqual({ isni: 'X', name: 'X', surname: 'X', email: 'X' });
  });
});
