import '@fontsource/roboto/300.css';
import '@fontsource/roboto/400.css';
import '@fontsource/roboto/500.css';
import './styles.css';

import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';

import App from './App';
import { createQueryClient } from './core/query-client';
import { KeycloakSession } from './core/auth/keycloak-session';
import { setTokenProvider } from './shared';

async function start(): Promise<void> {
  // Sign-in with Keycloak (OIDC); the session is known before the first render
  const session = new KeycloakSession();
  await session.init();
  // API requests carry the access token of the signed-in user
  setTokenProvider(() => session.token());

  createRoot(document.getElementById('root')!).render(
    <StrictMode>
      <App session={session} queryClient={createQueryClient()} />
    </StrictMode>,
  );
}

void start();
