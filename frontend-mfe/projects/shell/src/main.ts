import { initFederation } from '@angular-architects/native-federation';

import type { LoadRemoteModule } from './app/core/federation/remote-routes';

// Federation must be initialized before anything imports a shared package (Angular, RxJS, @bm/shared):
// this file only imports types; the app itself is in ./bootstrap.
// federation.manifest.json maps the remote names to their remoteEntry.json (dev: the remotes' dev
// servers; docker: nginx paths, see docker/federation.manifest.json). A remote that is down is skipped
// here; loading its routes then fails and the shell shows a "not available" page instead.
const unavailable: LoadRemoteModule = remoteName => Promise.reject(new Error(`Federation not initialized, cannot load ${remoteName}`));

initFederation('federation.manifest.json', { hostRemoteEntry: { url: './remoteEntry.json' } })
  .then(federation => federation.loadRemoteModule as LoadRemoteModule, err => {
    console.error(err);
    return unavailable;
  })
  .then(loadRemoteModule => import('./bootstrap').then(m => m.bootstrap(loadRemoteModule)))
  .catch(err => console.error(err));
