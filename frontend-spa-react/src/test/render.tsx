import { render } from '@testing-library/react';
import { MemoryRouter } from 'react-router';

import { AppProviders, AppRoutes } from '../App';
import { createQueryClient } from '../core/query-client';
import { StaticSession, type AuthUser } from '../shared';

export const LIBRARIAN: AuthUser = { name: 'Lena Librarian', librarian: true };
export const READER: AuthUser = { name: 'Rita Reader', librarian: false };

/** The whole app at [path], with [user] signed in (default: nobody) and the session spied on. */
export function renderApp(path: string, user: AuthUser | null = null) {
  const session = new StaticSession(user);
  const login = vi.spyOn(session, 'login');
  const result = render(
    <AppProviders session={session} queryClient={createQueryClient()}>
      <MemoryRouter initialEntries={[path]}>
        <AppRoutes />
      </MemoryRouter>
    </AppProviders>,
  );
  return { ...result, session, login };
}

/** A recorded request to the mocked `fetch`. */
export interface Call {
  method: string;
  path: string;
  search: string;
  body: unknown;
  headers: Headers;
}

type Reply = { status?: number; body?: unknown } | ((call: Call) => { status?: number; body?: unknown });

/**
 * Mocks `fetch`: [routes] maps `"GET /api/authors"` to a reply (unknown requests get 404). Returns the calls made.
 */
export function mockFetch(routes: Record<string, Reply>): Call[] {
  const calls: Call[] = [];
  vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
    const url = new URL(String(input), 'http://localhost');
    const call: Call = {
      method: init?.method ?? 'GET',
      path: decodeURIComponent(url.pathname),
      search: url.search,
      body: init?.body ? JSON.parse(String(init.body)) : undefined,
      headers: new Headers(init?.headers),
    };
    calls.push(call);
    const reply = routes[`${call.method} ${call.path}`];
    const { status = 200, body } = (typeof reply === 'function' ? reply(call) : reply) ?? { status: 404 };
    return new Response(body === undefined ? null : JSON.stringify(body), {
      status,
      headers: { 'Content-Type': 'application/json' },
    });
  });
  return calls;
}

/** A one-page list response. */
export function pageOf<T>(content: T[]) {
  return { content, page: 0, size: 20, totalElements: content.length, totalPages: 1 };
}
