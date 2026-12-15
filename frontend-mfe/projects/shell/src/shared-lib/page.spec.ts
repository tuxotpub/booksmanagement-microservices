import { TestBed } from '@angular/core/testing';
import { HttpClient, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { getAllPages, getPage } from '@bm/shared';

describe('paging', () => {
  let http: HttpClient;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpClient);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('getPage should ask for the page', () => {
    getPage(http, '/api/books', { page: 2, size: 10 }).subscribe();
    expect(httpMock.expectOne('/api/books?page=2&size=10').request.method).toBe('GET');
  });

  it('getAllPages should load every page, in order', () => {
    let result: string[] | undefined;
    getAllPages<string>(http, '/api/books').subscribe(all => result = all);
    httpMock.expectOne('/api/books?page=0&size=100').flush({ content: ['a', 'b'], page: 0, size: 100, totalElements: 3, totalPages: 2 });
    expect(result).toBeUndefined();
    httpMock.expectOne('/api/books?page=1&size=100').flush({ content: ['c'], page: 1, size: 100, totalElements: 3, totalPages: 2 });
    expect(result).toEqual(['a', 'b', 'c']);
  });

  it('getAllPages should return an empty list when there is nothing', () => {
    let result: string[] | undefined;
    getAllPages<string>(http, '/api/books').subscribe(all => result = all);
    httpMock.expectOne('/api/books?page=0&size=100').flush({ content: [], page: 0, size: 100, totalElements: 0, totalPages: 0 });
    expect(result).toEqual([]);
  });
});
