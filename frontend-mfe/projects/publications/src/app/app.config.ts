import { ApplicationConfig, provideBrowserGlobalErrorListeners, provideZonelessChangeDetection } from '@angular/core';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';

import { routes } from './app.routes';

/** Standalone dev app only; in the shell, the shell's providers apply (see projects/shell/src/app/app.config.ts). */
export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideZonelessChangeDetection(),
    // Route params (`:id`) and route data (the resolved `publication`) are bound to component inputs.
    provideRouter(routes, withComponentInputBinding()),
    provideHttpClient()
  ]
};
