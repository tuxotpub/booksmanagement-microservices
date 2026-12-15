import { Routes } from '@angular/router';

import { AUTHORS_ROUTE } from '@bm/shared';

/** Standalone dev app: the exposed routes, mounted where the shell mounts them. */
export const routes: Routes = [
  { path: AUTHORS_ROUTE, loadChildren: () => import('./features/authors/authors.routes').then(m => m.AUTHOR_ROUTES) },
  { path: '**', redirectTo: AUTHORS_ROUTE }
];
