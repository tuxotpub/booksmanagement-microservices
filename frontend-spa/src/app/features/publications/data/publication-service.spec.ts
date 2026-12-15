import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { Page } from '../../../shared';
import { Publication } from './publication';
import { PublicationService } from './publication-service';

describe('PublicationService', () => {
  let service: PublicationService;
  let httpMock: HttpTestingController;

  const publication: Publication = { isbn: '978-3-16-148410-0', title: 'Jane', description: null, releaseDate: '01.07.2016', type: null, authors: [{ isni: '0000000121000024', name: 'N', surname: 'S', email: 'e@test.com', status: 'CONFIRMED' }] };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(PublicationService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('getPublications should GET a page of /api/books', () => {
    let result: Page<Publication> | undefined;
    service.getPublications({ page: 1, size: 20 }).subscribe(res => result = res);
    const req = httpMock.expectOne('/api/books?page=1&size=20');
    expect(req.request.method).toBe('GET');
    const page: Page<Publication> = { content: [publication], page: 1, size: 20, totalElements: 21, totalPages: 2 };
    req.flush(page);
    expect(result).toEqual(page);
  });

  it('getPublication should GET /api/books/{isbn}', () => {
    service.getPublication('978-3-16-148410-0').subscribe();
    expect(httpMock.expectOne('/api/books/978-3-16-148410-0').request.method).toBe('GET');
  });

  it('should encode the ISBN in the path', () => {
    service.getPublication('a/b c').subscribe();
    expect(httpMock.expectOne('/api/books/a%2Fb%20c').request.method).toBe('GET');
  });

  it('createPublication should POST /api/admin/books', () => {
    service.createPublication(publication).subscribe();
    const req = httpMock.expectOne('/api/admin/books');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual(publication);
  });

  it('updatePublication should PUT /api/admin/books', () => {
    service.updatePublication(publication).subscribe();
    const req = httpMock.expectOne('/api/admin/books');
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual(publication);
  });

  it('deletePublication should DELETE /api/admin/books/{isbn}', () => {
    service.deletePublication('978-3-16-148410-0').subscribe();
    expect(httpMock.expectOne('/api/admin/books/978-3-16-148410-0').request.method).toBe('DELETE');
  });
});
