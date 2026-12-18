import { createContext, use, useSyncExternalStore } from 'react';

/** The signed-in user, as the UI needs it (read from the Keycloak access token). */
export interface AuthUser {
  /** Display name. */
  readonly name: string;
  /** Realm role `librarian` (the only role): adds, edits and deletes authors and publications. */
  readonly librarian: boolean;
}

/**
 * The session contract the features use: who is signed in, and how to sign in/out. The app provides the
 * implementation (`core/auth/keycloak-session.ts`) through [AuthContext]; without one (tests) nobody is signed in.
 */
export interface AuthSession {
  /** Null while signed out. */
  user(): AuthUser | null;
  /** Calls [listener] whenever [user] changes; returns the unsubscribe function. */
  subscribe(listener: () => void): () => void;
  login(): void;
  logout(): void;
  /** A valid access token (renewed when about to expire), or null when signed out. */
  token(): Promise<string | null>;
}

/** A fixed user (or nobody): the default session, and the one tests provide. */
export class StaticSession implements AuthSession {
  constructor(private readonly fixedUser: AuthUser | null) {}

  user(): AuthUser | null {
    return this.fixedUser;
  }
  subscribe(): () => void {
    return () => undefined;
  }
  login(): void {
    // nothing to do: the user is fixed
  }
  logout(): void {
    // nothing to do: the user is fixed
  }
  token(): Promise<string | null> {
    return Promise.resolve(this.fixedUser ? 'test-token' : null);
  }
}

export const AuthContext = createContext<AuthSession>(new StaticSession(null));

export function useAuthSession(): AuthSession {
  return use(AuthContext);
}

/** The signed-in user (re-renders on sign-in/out and token refresh), or null. */
export function useUser(): AuthUser | null {
  const session = useAuthSession();
  return useSyncExternalStore(
    (listener) => session.subscribe(listener),
    () => session.user(),
  );
}

/**
 * Add, edit and delete authors and publications: librarians. Reading is public. The services enforce the same
 * rule (403 otherwise); the UI only hides what the user may not do.
 */
export function canEdit(user: AuthUser | null): boolean {
  return !!user?.librarian;
}

/** [canEdit] for the current user. */
export function useCanEdit(): boolean {
  return canEdit(useUser());
}
