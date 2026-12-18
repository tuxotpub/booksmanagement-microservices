import { API_URL } from './api';

/**
 * A request the backend answered with an error status. `body` is the parsed RFC 9457 problem
 * (`{ type, title, status, detail, instance, correlationId, errors? }`) when there is one.
 */
export class HttpError extends Error {
  constructor(
    readonly status: number,
    readonly body: unknown,
  ) {
    super(`HTTP ${status}`);
    this.name = 'HttpError';
  }
}

/** True for an [HttpError] with [status]. */
export function isHttpStatus(err: unknown, status: number): boolean {
  return err instanceof HttpError && err.status === status;
}

type TokenProvider = () => Promise<string | null>;

let tokenProvider: TokenProvider = () => Promise.resolve(null);

/**
 * Where the access token of the signed-in user comes from (the app sets the session's, see main.tsx). It is sent
 * to the backend APIs (`API_URL`) only, never to another origin.
 */
export function setTokenProvider(provider: TokenProvider): void {
  tokenProvider = provider;
}

export interface RequestOptions {
  params?: Record<string, string | number>;
  body?: unknown;
}

/** One JSON request; resolves with the parsed body (undefined if there is none), rejects with an [HttpError]. */
export async function request<T>(method: string, url: string, { params, body }: RequestOptions = {}): Promise<T> {
  const headers = new Headers({ Accept: 'application/json' });
  if (body !== undefined) {
    headers.set('Content-Type', 'application/json');
  }
  if (url.startsWith(`${API_URL}/`)) {
    const token = await tokenProvider();
    if (token) {
      headers.set('Authorization', `Bearer ${token}`);
    }
  }
  const query = params
    ? `?${new URLSearchParams(Object.entries(params).map(([key, value]) => [key, String(value)]))}`
    : '';
  const response = await fetch(`${url}${query}`, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const text = await response.text();
  const parsed: unknown = text ? parseJson(text) : undefined;
  if (!response.ok) {
    throw new HttpError(response.status, parsed);
  }
  return parsed as T;
}

function parseJson(text: string): unknown {
  try {
    return JSON.parse(text);
  } catch {
    return text;
  }
}

export const http = {
  get: <T>(url: string, params?: RequestOptions['params']) => request<T>('GET', url, { params }),
  post: <T>(url: string, body: unknown) => request<T>('POST', url, { body }),
  put: <T>(url: string, body: unknown) => request<T>('PUT', url, { body }),
  delete: <T>(url: string) => request<T>('DELETE', url),
};
