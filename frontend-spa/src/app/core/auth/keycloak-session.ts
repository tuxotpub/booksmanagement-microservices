import { Injectable, signal } from '@angular/core';
import Keycloak, { KeycloakTokenParsed } from 'keycloak-js';

import { AuthSession, AuthUser } from '../../shared';

/** Runtime configuration, set by `config.js` (loaded by index.html before the app). */
interface BmConfig {
  authUrl?: string;
}

/**
 * Keycloak as the browser reaches it: `config.js` (docker: `BM_AUTH_URL`, written at container start), else the
 * compose default. Realm and client are fixed by `keycloak/realm-booksmanagement.json`.
 */
export const AUTH_CONFIG = {
  url: ((globalThis as { __BM_CONFIG__?: BmConfig }).__BM_CONFIG__?.authUrl || 'http://localhost:8180').replace(/\/+$/, ''),
  realm: 'booksmanagement',
  clientId: 'bm-ui'
};

/** The app starts signed out rather than waiting longer for Keycloak (keycloak-js' silent check has no timeout). */
const INIT_TIMEOUT_MS = 8000;

function withTimeout<T>(promise: Promise<T>, ms: number): Promise<T> {
  return new Promise<T>((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error(`no answer within ${ms} ms`)), ms);
    promise.then(
      value => { clearTimeout(timer); resolve(value); },
      err => { clearTimeout(timer); reject(err); }
    );
  });
}

/** Claims of the realm's access tokens the UI reads. */
interface BmTokenClaims extends KeycloakTokenParsed {
  name?: string;
  preferred_username?: string;
}

/**
 * The [AuthSession] of the app: OpenID Connect with Keycloak (authorization code flow + PKCE, public client
 * `bm-ui`, tokens kept in memory only). On start-up `check-sso` finds an existing Keycloak session silently
 * (`silent-check-sso.html`), so a reload keeps the user signed in. Users are created in Keycloak by its admin (no
 * self sign-up); the realm role `librarian` lets them edit.
 */
@Injectable({ providedIn: 'root' })
export class KeycloakSession extends AuthSession {

  private readonly keycloak = new Keycloak(AUTH_CONFIG);
  private readonly state = signal<AuthUser | null>(null);

  readonly user = this.state.asReadonly();

  /** Run once before the app starts (app initializer). Keycloak being down only means: signed out. */
  async init(): Promise<void> {
    this.keycloak.onTokenExpired = () => void this.token();
    this.keycloak.onAuthLogout = () => this.state.set(null);
    try {
      const authenticated = await withTimeout(this.keycloak.init({
        onLoad: 'check-sso',
        pkceMethod: 'S256',
        silentCheckSsoRedirectUri: `${location.origin}/silent-check-sso.html`,
        checkLoginIframe: false,
        messageReceiveTimeout: 5000
      }), INIT_TIMEOUT_MS);
      if (authenticated) {
        this.refreshUser();
      }
    } catch (err) {
      console.warn('Sign-in is not available (Keycloak unreachable?)', err);
    }
  }

  login(): void {
    void this.keycloak.login({ redirectUri: location.href });
  }

  logout(): void {
    void this.keycloak.logout({ redirectUri: `${location.origin}/` });
  }

  async token(): Promise<string | null> {
    if (!this.keycloak.authenticated) {
      return null;
    }
    try {
      if (await this.keycloak.updateToken(30)) {
        this.refreshUser();
      }
      return this.keycloak.token ?? null;
    } catch {
      // the Keycloak session ended (expired, logged out elsewhere)
      this.keycloak.clearToken();
      this.state.set(null);
      return null;
    }
  }

  private refreshUser(): void {
    const claims = this.keycloak.tokenParsed as BmTokenClaims | undefined;
    if (!claims) {
      this.state.set(null);
      return;
    }
    const roles = claims.realm_access?.roles ?? [];
    this.state.set({
      name: claims.name || claims.preferred_username || 'Signed in',
      librarian: roles.includes('librarian')
    });
  }
}
