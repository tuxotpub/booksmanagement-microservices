import { bootstrapApplication } from '@angular/platform-browser';

import { App } from './app/app';
import { appConfig } from './app/app.config';
import { LOAD_REMOTE_MODULE, LoadRemoteModule } from './app/core/federation/remote-routes';

/** Starts the shell once federation is initialized (see main.ts). */
export function bootstrap(loadRemoteModule: LoadRemoteModule) {
  return bootstrapApplication(App, {
    providers: [...appConfig.providers, { provide: LOAD_REMOTE_MODULE, useValue: loadRemoteModule }]
  });
}
