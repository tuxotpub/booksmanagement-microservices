import { inject } from '@angular/core';
import { RedirectCommand, ResolveFn, Router } from '@angular/router';
import { Observable, catchError, of } from 'rxjs';

import { Publication, publicationLink } from './publication';
import { PublicationService } from './publication-service';

export function blankPublication(): Publication {
  return { isbn: null, title: '', description: '', releaseDate: null, type: '', authors: [] };
}

/**
 * Resolves the `publication` route data of the form: the publication of the `:isbn` path param (edit), or
 * a blank one (`isbn: null`) on `/publications/new`. A publication that cannot be loaded redirects
 * to its page, which says what went wrong.
 */
export const publicationResolver: ResolveFn<Publication> = (route): Observable<Publication | RedirectCommand> => {
  const isbn = route.paramMap.get('isbn');
  if (isbn === null) {
    return of(blankPublication());
  }
  const router = inject(Router);
  return inject(PublicationService).getPublication(isbn).pipe(
    catchError(() => of(new RedirectCommand(router.createUrlTree(publicationLink(isbn)))))
  );
};
