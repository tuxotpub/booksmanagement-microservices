import Keycloak, { type KeycloakTokenParsed } from 'keycloak-js';

import { BM_CONFIG, type AuthSession, type AuthUser } from '../../shared';

/**
 * Keycloak as the browser reaches it: `config.js` (docker: `BM_AUTH_URL`, written at container start), else the
 * compose default. Realm and client are fixed by `keycloak/realm-booksmanagement.json`.
 */
export const AUTH_CONFIG = {
  url: (BM_CONFIG.authUrl || 'http://localhost:8180').replace(/\/+$/, ''),
  realm: 'booksmanagement',
  clientId: 'bm-ui',
};

/** The app starts signed out rather than waiting longer for Keycloak (keycloak-js' silent check has no timeout). */
const INIT_TIMEOUT_MS = 8000;

function withTimeout<T>(promise: Promise<T>, ms: number): Promise<T> {
  return new Promise<T>((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error(`no answer within ${ms} ms`)), ms);
    promise.then(
      (value) => {
        clearTimeout(timer);
        resolve(value);
      },
      (err: unknown) => {
        clearTimeout(timer);
        reject(err instanceof Error ? err : new Error(String(err)));
      },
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
export class KeycloakSession implements AuthSession {
  private readonly keycloak = new Keycloak(AUTH_CONFIG);
  private current: AuthUser | null = null;
  private readonly listeners = new Set<() => void>();

  /** Run once before the app renders (main.tsx). Keycloak being down only means: signed out. */
  async init(): Promise<void> {
    this.keycloak.onTokenExpired = () => void this.token();
    this.keycloak.onAuthLogout = () => this.setUser(null);
    try {
      const authenticated = await withTimeout(
        this.keycloak.init({
          onLoad: 'check-sso',
          pkceMethod: 'S256',
          silentCheckSsoRedirectUri: `${location.origin}/silent-check-sso.html`,
          checkLoginIframe: false,
          messageReceiveTimeout: 5000,
        }),
        INIT_TIMEOUT_MS,
      );
      if (authenticated) {
        this.refreshUser();
      }
    } catch (err) {
      console.warn('Sign-in is not available (Keycloak unreachable?)', err);
    }
  }

  user(): AuthUser | null {
    return this.current;
  }

  subscribe(listener: () => void): () => void {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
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
      this.setUser(null);
      return null;
    }
  }

  private refreshUser(): void {
    const claims = this.keycloak.tokenParsed as BmTokenClaims | undefined;
    if (!claims) {
      this.setUser(null);
      return;
    }
    const roles = claims.realm_access?.roles ?? [];
    const name = claims.name || claims.preferred_username || 'Signed in';
    const librarian = roles.includes('librarian');
    // a new object only when something changed (useSyncExternalStore compares snapshots by identity)
    if (this.current?.name !== name || this.current.librarian !== librarian) {
      this.setUser({ name, librarian });
    }
  }

  private setUser(user: AuthUser | null): void {
    this.current = user;
    this.listeners.forEach((listener) => listener());
  }
}
