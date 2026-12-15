import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRouteSnapshot, RedirectCommand, RouterStateSnapshot, convertToParamMap, provideRouter } from '@angular/router';
import { Observable, firstValueFrom } from 'rxjs';

import { Author } from './author';
import { authorResolver, blankAuthor } from './author-resolver';

describe('authorResolver', () => {
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  function resolve(params: Record<string, string>): Promise<Author | RedirectCommand> {
    const route = { paramMap: convertToParamMap(params) } as ActivatedRouteSnapshot;
    return firstValueFrom(TestBed.runInInjectionContext(() =>
      authorResolver(route, {} as RouterStateSnapshot) as Observable<Author | RedirectCommand>));
  }

  it('should give a blank author without ISNI (create)', async () => {
    expect(await resolve({})).toEqual(blankAuthor());
  });

  it('should load the author of the isni param (edit)', async () => {
    const resolved = resolve({ isni: '0000000121000032' });
    httpMock.expectOne('/api/authors/0000000121000032').flush({ ...blankAuthor(), isni: '0000000121000032', name: 'Bob' });
    expect(await resolved).toEqual(expect.objectContaining({ isni: '0000000121000032', name: 'Bob' }));
  });

  it('should redirect to the author page when it cannot be loaded', async () => {
    const resolved = resolve({ isni: '0000000121000999' });
    httpMock.expectOne('/api/authors/0000000121000999').flush(null, { status: 404, statusText: 'Not Found' });
    const result = await resolved;
    expect(result).toBeInstanceOf(RedirectCommand);
    expect((result as RedirectCommand).redirectTo.toString()).toBe('/authors/0000000121000999');
  });
});
