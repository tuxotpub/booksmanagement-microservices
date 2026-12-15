import { Routes } from '@angular/router';

import { AUTHORS_ROUTE, PUBLICATIONS_ROUTE } from './shared';

/** The home page and one lazy-loaded feature per aggregate. */
export const routes: Routes = [
  { path: '', pathMatch: 'full', title: 'Books Manager', loadComponent: () => import('./features/home/home').then(m => m.Home) },
  { path: AUTHORS_ROUTE, loadChildren: () => import('./features/authors/authors.routes').then(m => m.AUTHOR_ROUTES) },
  { path: PUBLICATIONS_ROUTE, loadChildren: () => import('./features/publications/publications.routes').then(m => m.PUBLICATION_ROUTES) },
  { path: '**', redirectTo: '' }
];
