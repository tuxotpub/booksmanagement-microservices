import { mockFetch } from '../test/render';
import { getAllPages } from './page';

describe('getAllPages', () => {
  it('loads page after page of the largest size', async () => {
    const calls = mockFetch({
      'GET /api/books': (call) => {
        const page = Number(new URLSearchParams(call.search).get('page'));
        return { body: { content: [`p${page}`], page, size: 100, totalElements: 3, totalPages: 3 } };
      },
    });

    expect(await getAllPages('/api/books')).toEqual(['p0', 'p1', 'p2']);
    expect(calls.map((call) => call.search)).toEqual(['?page=0&size=100', '?page=1&size=100', '?page=2&size=100']);
  });
});
