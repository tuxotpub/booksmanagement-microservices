import { inject } from '@angular/core';
import { RedirectCommand, ResolveFn, Router } from '@angular/router';
import { Observable, catchError, of } from 'rxjs';

import { Author, authorLink } from './author';
import { AuthorService } from './author-service';

export function blankAuthor(): Author {
  return { isni: null, name: '', surname: '', email: '', publications: [] };
}

/**
 * Resolves the `author` route data of the form: the author of the `:isni` path param (edit), or a blank
 * one (`isni: null`) on `/authors/new`. An author that cannot be loaded redirects to its page,
 * which says what went wrong.
 */
export const authorResolver: ResolveFn<Author> = (route): Observable<Author | RedirectCommand> => {
  const isni = route.paramMap.get('isni');
  if (isni === null) {
    return of(blankAuthor());
  }
  const router = inject(Router);
  return inject(AuthorService).getAuthor(isni).pipe(
    catchError(() => of(new RedirectCommand(router.createUrlTree(authorLink(isni)))))
  );
};
