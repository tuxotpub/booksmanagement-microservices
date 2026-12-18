import { http } from './http';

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

export function getPage<T>(url: string, { page, size }: PageRequest): Promise<Page<T>> {
  return http.get<Page<T>>(url, { page, size });
}

/** The whole list, loaded page after page: for options and labels, not for tables. */
export async function getAllPages<T>(url: string): Promise<T[]> {
  const all: T[] = [];
  for (let page = 0; ; page++) {
    const loaded = await getPage<T>(url, { page, size: MAX_PAGE_SIZE });
    all.push(...loaded.content);
    if (loaded.page + 1 >= loaded.totalPages) {
      return all;
    }
  }
}
