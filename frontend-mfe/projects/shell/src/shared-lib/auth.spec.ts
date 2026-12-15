// Tests of @bm/shared auth (see save-errors.spec.ts).

import { TestBed } from '@angular/core/testing';
import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRouteSnapshot, Router, RouterStateSnapshot, UrlTree, provideRouter } from '@angular/router';
import { firstValueFrom } from 'rxjs';

import { AuthSession, AuthUser, StaticSession, authInterceptor, canEdit, librarianOnly } from '@bm/shared';

const LIBRARIAN: AuthUser = { name: 'L', librarian: true };
/** Signed in, but without the role `librarian`: may only read. */
const READER: AuthUser = { name: 'R', librarian: false };

describe('auth', () => {
  it('only librarians edit, as in the services', () => {
    expect([LIBRARIAN, READER, null].map(canEdit)).toEqual([true, false, false]);
  });

  describe('librarianOnly', () => {
    function run(user: AuthUser | null) {
      const session = new StaticSession(user);
      const login = vi.spyOn(session, 'login');
      TestBed.configureTestingModule({ providers: [provideRouter([]), { provide: AuthSession, useValue: session }] });
      const guard = librarianOnly(['/', 'authors']);
      const result = TestBed.runInInjectionContext(() => guard({} as ActivatedRouteSnapshot, {} as RouterStateSnapshot));
      return { result, login };
    }

    it('lets librarians in', () => {
      expect(run(LIBRARIAN).result).toBe(true);
    });

    it('sends others to the list', () => {
      const { result } = run(READER);
      expect(TestBed.inject(Router).serializeUrl(result as UrlTree)).toBe('/authors');
    });

    it('sends signed-out users to the login', () => {
      const { result, login } = run(null);
      expect(result).toBe(false);
      expect(login).toHaveBeenCalled();
    });
  });

  describe('authInterceptor', () => {
    function setup(user: AuthUser | null) {
      TestBed.configureTestingModule({
        providers: [
          provideHttpClient(withInterceptors([authInterceptor])),
          provideHttpClientTesting(),
          { provide: AuthSession, useValue: new StaticSession(user) }
        ]
      });
      return { http: TestBed.inject(HttpClient), httpMock: TestBed.inject(HttpTestingController) };
    }

    it('adds the token to API requests', async () => {
      const { http, httpMock } = setup(LIBRARIAN);
      const done = firstValueFrom(http.get('/api/books'));
      await Promise.resolve();
      const req = httpMock.expectOne('/api/books');
      expect(req.request.headers.get('Authorization')).toBe('Bearer test-token');
      req.flush([]);
      await done;
      httpMock.verify();
    });

    it('sends no token when signed out, nor to other origins', async () => {
      const { http, httpMock } = setup(LIBRARIAN);
      void firstValueFrom(http.get('https://fonts.example/x'));
      expect(httpMock.expectOne('https://fonts.example/x').request.headers.has('Authorization')).toBe(false);

      TestBed.resetTestingModule();
      const anonymous = setup(null);
      void firstValueFrom(anonymous.http.get('/api/books'));
      await Promise.resolve();
      expect(anonymous.httpMock.expectOne('/api/books').request.headers.has('Authorization')).toBe(false);
    });
  });
});
