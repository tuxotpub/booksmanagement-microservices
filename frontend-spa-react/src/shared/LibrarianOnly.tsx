import { useEffect, type ReactNode } from 'react';
import { Navigate } from 'react-router';

import { canEdit, useAuthSession, useUser } from './auth';

/**
 * Route guard of the create/edit pages: lets librarians in; sends a signed-out user to the login (back to this
 * page afterwards) and anybody else to [otherwise] (the feature's list).
 */
export function LibrarianOnly({ otherwise, children }: { otherwise: string; children: ReactNode }) {
  const session = useAuthSession();
  const user = useUser();
  useEffect(() => {
    if (!user) {
      session.login();
    }
  }, [session, user]);
  if (!user) {
    return null;
  }
  return canEdit(user) ? children : <Navigate to={otherwise} replace />;
}
