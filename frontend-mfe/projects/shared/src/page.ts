import { HttpClient } from '@angular/common/http';
import { EMPTY, Observable, expand, reduce } from 'rxjs';

/** Which part of a list to load: the `page`-th page (from 0) of `size` items. */
export interface PageRequest {
  page: number;
  size: number;
}

/** JSON shape of every list endpoint: one page of the list, ordered by public key (ISNI/ISBN). */
export interface Page<T> extends PageRequest {
  content: T[];
  totalElements: number;
  totalPages: number;
}

export const PAGE_SIZE_OPTIONS = [10, 20, 50, 100];
export const DEFAULT_PAGE_SIZE = 20;
/** Largest page the services return (`PageDto.MAX_SIZE`). */
export const MAX_PAGE_SIZE = 100;

export function getPage<T>(http: HttpClient, url: string, { page, size }: PageRequest): Observable<Page<T>> {
  return http.get<Page<T>>(url, { params: { page, size } });
}

/** The whole list, loaded page after page: for options and labels, not for tables. */
export function getAllPages<T>(http: HttpClient, url: string): Observable<T[]> {
  const load = (page: number) => getPage<T>(http, url, { page, size: MAX_PAGE_SIZE });
  return load(0).pipe(
    expand(({ page, totalPages }) => page + 1 < totalPages ? load(page + 1) : EMPTY),
    reduce((all, { content }) => [...all, ...content], [] as T[])
  );
}
