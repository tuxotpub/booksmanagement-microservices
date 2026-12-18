import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';

import type { PageRequest } from '../../../shared';
import type { Author } from './author';
import { authorKeys, authorService } from './author-service';
import { getPublicationOptions, publicationLookupKey } from './publication-lookup';

/*
 * The feature's server state (TanStack Query): query keys, cache invalidation and loading policy live here, so the
 * pages only render. Navigation after a mutation stays in the page (`mutate(value, { onSuccess })`).
 */

/** GET /api/authors, one page; the last page loaded stays on screen while another one loads. */
export function useAuthorPage(request: PageRequest) {
  return useQuery({
    queryKey: authorKeys.page(request),
    queryFn: () => authorService.getAuthors(request),
    placeholderData: keepPreviousData,
  });
}

/** GET /api/authors/{isni}; nothing is loaded for `null` (the create form). */
export function useAuthor(isni: string | null) {
  return useQuery({
    queryKey: authorKeys.one(isni ?? ''),
    queryFn: () => authorService.getAuthor(isni!),
    enabled: isni !== null,
  });
}

/** The publications to choose from in the form (GET /api/books, all pages). */
export function usePublicationOptions() {
  return useQuery({ queryKey: publicationLookupKey, queryFn: getPublicationOptions });
}

/** Creates ([isCreate]) or updates an author; the author lists and pages are reloaded afterwards. */
export function useSaveAuthor(isCreate: boolean) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (author: Author) =>
      isCreate ? authorService.createAuthor(author) : authorService.updateAuthor(author),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: authorKeys.all }),
  });
}

/** Deletes the author with the ISNI given to `mutate`; its page leaves the cache, the lists are reloaded. */
export function useDeleteAuthor() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (isni: string) => authorService.deleteAuthor(isni),
    onSuccess: async (_, isni) => {
      queryClient.removeQueries({ queryKey: authorKeys.one(isni) });
      await queryClient.invalidateQueries({ queryKey: authorKeys.all });
    },
  });
}
