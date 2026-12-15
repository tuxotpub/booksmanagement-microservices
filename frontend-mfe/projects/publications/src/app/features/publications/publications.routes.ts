import { Routes } from '@angular/router';

import { PUBLICATIONS_ROUTE, librarianOnly } from '@bm/shared';
import { publicationResolver } from './data/publication-resolver';

/** Create/edit pages: librarians (others are sent to the list, signed-out users to the login). */
const librarians = librarianOnly(['/', PUBLICATIONS_ROUTE]);

/**
 * The publications micro-frontend, exposed to the shell as `./routes` (federation.config.mjs) and mounted
 * at `/publications` (`PUBLICATIONS_ROUTE`). Each page is its own chunk.
 * Publications are addressed by ISBN (`/publications/978-3-16-148410-0`).
 */
export const PUBLICATION_ROUTES: Routes = [
  {
    path: '',
    title: 'Publications',
    loadComponent: () => import('./publication-list/publication-list').then(m => m.PublicationList)
  },
  {
    path: 'new',
    title: 'New publication',
    loadComponent: () => import('./publication-form/publication-form').then(m => m.PublicationForm),
    canActivate: [librarians],
    resolve: { publication: publicationResolver }
  },
  {
    path: ':isbn',
    title: 'Publication',
    loadComponent: () => import('./publication-detail/publication-detail').then(m => m.PublicationDetail)
  },
  {
    path: ':isbn/edit',
    title: 'Edit publication',
    loadComponent: () => import('./publication-form/publication-form').then(m => m.PublicationForm),
    canActivate: [librarians],
    resolve: { publication: publicationResolver }
  }
];
