import { Routes } from '@angular/router';

import { AUTHORS_ROUTE, librarianOnly } from '@bm/shared';
import { authorResolver } from './data/author-resolver';

/** Create/edit pages: librarians (others are sent to the list, signed-out users to the login). */
const librarians = librarianOnly(['/', AUTHORS_ROUTE]);

/**
 * The authors micro-frontend, exposed to the shell as `./routes` (federation.config.mjs) and mounted at
 * `/authors` (`AUTHORS_ROUTE`). Each page is its own chunk.
 * Authors are addressed by ISNI (`/authors/000000012146438X`).
 */
export const AUTHOR_ROUTES: Routes = [
  {
    path: '',
    title: 'Authors',
    loadComponent: () => import('./author-list/author-list').then(m => m.AuthorList)
  },
  {
    path: 'new',
    title: 'New author',
    loadComponent: () => import('./author-form/author-form').then(m => m.AuthorForm),
    canActivate: [librarians],
    resolve: { author: authorResolver }
  },
  {
    path: ':isni',
    title: 'Author',
    loadComponent: () => import('./author-detail/author-detail').then(m => m.AuthorDetail)
  },
  {
    path: ':isni/edit',
    title: 'Edit author',
    loadComponent: () => import('./author-form/author-form').then(m => m.AuthorForm),
    canActivate: [librarians],
    resolve: { author: authorResolver }
  }
];
