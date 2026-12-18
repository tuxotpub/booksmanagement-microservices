import { mockFetch } from '../test/render';
import { HttpError, http, setTokenProvider } from './http';

describe('http', () => {
  afterEach(() => setTokenProvider(() => Promise.resolve(null)));

  it('sends the access token to the APIs only', async () => {
    setTokenProvider(() => Promise.resolve('abc'));
    const calls = mockFetch({ 'GET /api/authors': { body: [] }, 'GET /elsewhere': { body: [] } });

    await http.get('/api/authors', { page: 1, size: 20 });
    await http.get('/elsewhere');

    expect(calls[0]!.headers.get('Authorization')).toBe('Bearer abc');
    expect(calls[0]!.search).toBe('?page=1&size=20');
    expect(calls[1]!.headers.has('Authorization')).toBe(false);
  });

  it('rejects an error status with the problem as HttpError', async () => {
    mockFetch({ 'POST /api/admin/books': { status: 409, body: { detail: 'duplicate' } } });

    const error = await http.post('/api/admin/books', { isbn: '1' }).catch((err: unknown) => err);

    expect(error).toBeInstanceOf(HttpError);
    expect(error).toMatchObject({ status: 409, body: { detail: 'duplicate' } });
  });
});
