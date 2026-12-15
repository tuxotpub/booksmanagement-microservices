import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRouteSnapshot, RedirectCommand, RouterStateSnapshot, convertToParamMap, provideRouter } from '@angular/router';
import { Observable, firstValueFrom } from 'rxjs';

import { Publication } from './publication';
import { publicationResolver, blankPublication } from './publication-resolver';

describe('publicationResolver', () => {
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  function resolve(params: Record<string, string>): Promise<Publication | RedirectCommand> {
    const route = { paramMap: convertToParamMap(params) } as ActivatedRouteSnapshot;
    return firstValueFrom(TestBed.runInInjectionContext(() =>
      publicationResolver(route, {} as RouterStateSnapshot) as Observable<Publication | RedirectCommand>));
  }

  it('should give a blank publication without ISBN (create)', async () => {
    expect(await resolve({})).toEqual(blankPublication());
  });

  it('should load the publication of the isbn param (edit)', async () => {
    const resolved = resolve({ isbn: 'isbn3' });
    httpMock.expectOne('/api/books/isbn3').flush({ ...blankPublication(), isbn: 'isbn3', title: 'Bob' });
    expect(await resolved).toEqual(expect.objectContaining({ isbn: 'isbn3', title: 'Bob' }));
  });

  it('should redirect to the publication page when it cannot be loaded', async () => {
    const resolved = resolve({ isbn: 'isbn9' });
    httpMock.expectOne('/api/books/isbn9').flush(null, { status: 404, statusText: 'Not Found' });
    const result = await resolved;
    expect(result).toBeInstanceOf(RedirectCommand);
    expect((result as RedirectCommand).redirectTo.toString()).toBe('/publications/isbn9');
  });
});
