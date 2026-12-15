import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { Page } from '../../../shared';
import { Author } from './author';
import { AuthorService } from './author-service';

describe('AuthorService', () => {
  let service: AuthorService;
  let httpMock: HttpTestingController;

  const ISNI = '000000012146438X';
  const author: Author = { isni: ISNI, name: 'Jane', surname: 'Doe', email: 'jane@test.com', publications: [{ isbn: 'isbn-2', title: 'T2', status: 'CONFIRMED' }] };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(AuthorService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('getAuthors should GET a page of /api/authors', () => {
    let result: Page<Author> | undefined;
    service.getAuthors({ page: 1, size: 20 }).subscribe(res => result = res);
    const req = httpMock.expectOne('/api/authors?page=1&size=20');
    expect(req.request.method).toBe('GET');
    const page: Page<Author> = { content: [author], page: 1, size: 20, totalElements: 21, totalPages: 2 };
    req.flush(page);
    expect(result).toEqual(page);
  });

  it('getAuthor should GET /api/authors/{isni}', () => {
    service.getAuthor(ISNI).subscribe();
    expect(httpMock.expectOne(`/api/authors/${ISNI}`).request.method).toBe('GET');
  });

  it('createAuthor should POST /api/admin/authors', () => {
    service.createAuthor(author).subscribe();
    const req = httpMock.expectOne('/api/admin/authors');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual(author);
  });

  it('updateAuthor should PUT /api/admin/authors', () => {
    service.updateAuthor(author).subscribe();
    const req = httpMock.expectOne('/api/admin/authors');
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual(author);
  });

  it('deleteAuthor should DELETE /api/admin/authors/{isni}', () => {
    service.deleteAuthor(ISNI).subscribe();
    expect(httpMock.expectOne(`/api/admin/authors/${ISNI}`).request.method).toBe('DELETE');
  });
});
