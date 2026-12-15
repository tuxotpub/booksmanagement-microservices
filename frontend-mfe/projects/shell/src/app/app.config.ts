import {
  ApplicationConfig,
  inject,
  provideAppInitializer,
  provideBrowserGlobalErrorListeners,
  provideZonelessChangeDetection
} from '@angular/core';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { provideHttpClient, withInterceptors } from '@angular/common/http';

import { AuthSession, authInterceptor } from '@bm/shared';
import { routes } from './app.routes';
import { KeycloakSession } from './core/auth/keycloak-session';

/**
 * Providers of the whole app, micro-frontends included: the remotes' routes run in the shell's injector,
 * so their services (providedIn: 'root') get this HttpClient (with the access token) and router configuration,
 * and their components get the shell's AuthSession (Keycloak). LOAD_REMOTE_MODULE is added by bootstrap.ts.
 */
export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    // No zone.js: change detection runs when signals read by a template change (or on template events).
    provideZonelessChangeDetection(),
    // Route params (`:id`) and route data (resolved aggregates) are bound to component inputs.
    provideRouter(routes, withComponentInputBinding()),
    // API requests carry the access token of the signed-in user
    provideHttpClient(withInterceptors([authInterceptor])),
    // Sign-in with Keycloak (OIDC); the session is known before the first navigation
    { provide: AuthSession, useExisting: KeycloakSession },
    provideAppInitializer(() => inject(KeycloakSession).init())
  ]
};
