import { toApiDate, toIsoDate } from './publication';

describe('publication dates', () => {
  it('toIsoDate should turn dd.MM.yyyy into yyyy-MM-dd, anything else into an empty string', () => {
    expect(toIsoDate('01.07.2016')).toBe('2016-07-01');
    expect(toIsoDate(null)).toBe('');
    expect(toIsoDate('2016-07-01')).toBe('');
  });

  it('toApiDate should turn yyyy-MM-dd into dd.MM.yyyy, anything else into null', () => {
    expect(toApiDate('2016-07-01')).toBe('01.07.2016');
    expect(toApiDate('')).toBeNull();
  });
});
