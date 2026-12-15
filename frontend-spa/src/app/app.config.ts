import {
  ApplicationConfig,
  inject,
  provideAppInitializer,
  provideBrowserGlobalErrorListeners,
  provideZonelessChangeDetection
} from '@angular/core';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { provideHttpClient, withInterceptors } from '@angular/common/http';

import { routes } from './app.routes';
import { KeycloakSession } from './core/auth/keycloak-session';
import { AuthSession, authInterceptor } from './shared';

/** Providers of the whole app; feature services are `providedIn: 'root'`. */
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
