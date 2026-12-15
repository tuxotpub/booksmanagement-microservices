import { HttpInterceptorFn } from '@angular/common/http';
import { Injectable, Signal, inject, signal } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { from, switchMap } from 'rxjs';

import { API_URL } from './api';

/** The signed-in user, as the UI needs it (read from the Keycloak access token). */
export interface AuthUser {
  /** Display name. */
  readonly name: string;
  /** Realm role `librarian` (the only role): adds, edits and deletes authors and publications. */
  readonly librarian: boolean;
}

/**
 * The session contract the features use: who is signed in, and how to sign in/out. The app provides the
 * implementation (`core/auth/keycloak-session.ts`, `{ provide: AuthSession, useExisting: KeycloakSession }`);
 * without one (tests) nobody is signed in.
 */
@Injectable({ providedIn: 'root', useFactory: () => new StaticSession(null) })
export abstract class AuthSession {
  /** Null while signed out. */
  abstract readonly user: Signal<AuthUser | null>;
  abstract login(): void;
  abstract logout(): void;
  /** A valid access token (renewed when about to expire), or null when signed out. */
  abstract token(): Promise<string | null>;
}

/** A fixed user (or nobody): the default session, and the one tests provide. */
export class StaticSession extends AuthSession {
  readonly user: Signal<AuthUser | null>;

  constructor(user: AuthUser | null) {
    super();
    this.user = signal(user).asReadonly();
  }

  login(): void {
    // nothing to do: the user is fixed
  }
  logout(): void {
    // nothing to do: the user is fixed
  }
  token(): Promise<string | null> {
    return Promise.resolve(this.user() ? 'test-token' : null);
  }
}

/**
 * Add, edit and delete authors and publications: librarians. Reading is public. The services enforce the same
 * rule (403 otherwise); the UI only hides what the user may not do.
 */
export function canEdit(user: AuthUser | null): boolean {
  return !!user?.librarian;
}

/**
 * Route guard of the create/edit pages: lets librarians in; sends a signed-out user to the login (back to this
 * page afterwards) and anybody else to [otherwise] (the feature's list).
 */
export function librarianOnly(otherwise: string[]): CanActivateFn {
  return () => {
    const session = inject(AuthSession);
    const user = session.user();
    if (!user) {
      session.login();
      return false;
    }
    return canEdit(user) || inject(Router).createUrlTree(otherwise);
  };
}

/** Adds the access token (if signed in) to the requests to the backend APIs, and to no other origin. */
export const authInterceptor: HttpInterceptorFn = (req, next) => {
  if (!req.url.startsWith(`${API_URL}/`)) {
    return next(req);
  }
  return from(inject(AuthSession).token()).pipe(
    switchMap(token => next(token ? req.clone({ setHeaders: { Authorization: `Bearer ${token}` } }) : req))
  );
};
