import { Routes } from '@angular/router';

import { PUBLICATIONS_ROUTE } from '@bm/shared';

/** Standalone dev app: the exposed routes, mounted where the shell mounts them. */
export const routes: Routes = [
  { path: PUBLICATIONS_ROUTE, loadChildren: () => import('./features/publications/publications.routes').then(m => m.PUBLICATION_ROUTES) },
  { path: '**', redirectTo: PUBLICATIONS_ROUTE }
];
