import { QueryClient } from '@tanstack/react-query';

/** Reads are cheap and the saga changes data in the background: no caching beyond the page shown, no retries. */
export function createQueryClient(): QueryClient {
  return new QueryClient({
    defaultOptions: {
      queries: { retry: false, refetchOnWindowFocus: false, staleTime: 0 },
      mutations: { retry: false },
    },
  });
}
