import { Routes } from '@angular/router';

import { AUTHORS_ROUTE, PUBLICATIONS_ROUTE } from '@bm/shared';
import { remoteRoutes } from './core/federation/remote-routes';

/** The shell's home, and one mount point per micro-frontend (loaded at runtime from its remote). */
export const routes: Routes = [
  { path: '', pathMatch: 'full', title: 'Books Manager', loadComponent: () => import('./features/home/home').then(m => m.Home) },
  { path: AUTHORS_ROUTE, loadChildren: remoteRoutes('authors', 'AUTHOR_ROUTES') },
  { path: PUBLICATIONS_ROUTE, loadChildren: remoteRoutes('publications', 'PUBLICATION_ROUTES') },
  { path: '**', redirectTo: '' }
];
