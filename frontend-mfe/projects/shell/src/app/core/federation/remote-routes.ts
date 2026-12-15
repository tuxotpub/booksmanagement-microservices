import { InjectionToken, inject } from '@angular/core';
import { LoadChildrenCallback, Routes } from '@angular/router';

/** Loads a module exposed by a remote (Native Federation's `loadRemoteModule` from `initFederation`). */
export type LoadRemoteModule = <TModule = unknown>(remoteName: string, exposedModule: string) => Promise<TModule>;

/** Provided by bootstrap.ts; tests provide a fake. */
export const LOAD_REMOTE_MODULE = new InjectionToken<LoadRemoteModule>('LOAD_REMOTE_MODULE');

/**
 * `loadChildren` for a micro-frontend: the routes array `exportName` of the remote's exposed `./routes`.
 * If the remote cannot be loaded (down, not deployed, incompatible), every URL below the mount point shows
 * the RemoteUnavailable page instead, so the rest of the shell keeps working.
 */
export function remoteRoutes(remoteName: string, exportName: string): LoadChildrenCallback {
  return () => {
    const loadRemoteModule = inject(LOAD_REMOTE_MODULE);
    return loadRemoteModule<Record<string, unknown>>(remoteName, './routes')
      .then(module => {
        const routes = module[exportName];
        if (!Array.isArray(routes)) {
          throw new Error(`Remote ${remoteName} exposes no ${exportName}`);
        }
        return routes as Routes;
      })
      .catch((): Routes => [{
        path: '**',
        title: 'Not available',
        loadComponent: () => import('./remote-unavailable/remote-unavailable').then(m => m.RemoteUnavailable),
        data: { remoteName }
      }]);
  };
}
