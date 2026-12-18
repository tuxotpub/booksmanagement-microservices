import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';

import type { PageRequest } from '../../../shared';
import { authorLookupKey, getAuthorOptions } from './author-lookup';
import type { Publication } from './publication';
import { publicationKeys, publicationService } from './publication-service';

/*
 * The feature's server state (TanStack Query): query keys, cache invalidation and loading policy live here, so the
 * pages only render. Navigation after a mutation stays in the page (`mutate(value, { onSuccess })`).
 */

/** GET /api/books, one page; the last page loaded stays on screen while another one loads. */
export function usePublicationPage(request: PageRequest) {
  return useQuery({
    queryKey: publicationKeys.page(request),
    queryFn: () => publicationService.getPublications(request),
    placeholderData: keepPreviousData,
  });
}

/** GET /api/books/{isbn}; nothing is loaded for `null` (the create form). */
export function usePublication(isbn: string | null) {
  return useQuery({
    queryKey: publicationKeys.one(isbn ?? ''),
    queryFn: () => publicationService.getPublication(isbn!),
    enabled: isbn !== null,
  });
}

/** The authors to choose from in the form (GET /api/authors, all pages). */
export function useAuthorOptions() {
  return useQuery({ queryKey: authorLookupKey, queryFn: getAuthorOptions });
}

/** Creates ([isCreate]) or updates a publication; the publication lists and pages are reloaded afterwards. */
export function useSavePublication(isCreate: boolean) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (publication: Publication) =>
      isCreate ? publicationService.createPublication(publication) : publicationService.updatePublication(publication),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: publicationKeys.all }),
  });
}

/** Deletes the publication with the ISBN given to `mutate`; its page leaves the cache, the lists are reloaded. */
export function useDeletePublication() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (isbn: string) => publicationService.deletePublication(isbn),
    onSuccess: async (_, isbn) => {
      queryClient.removeQueries({ queryKey: publicationKeys.one(isbn) });
      await queryClient.invalidateQueries({ queryKey: publicationKeys.all });
    },
  });
}
