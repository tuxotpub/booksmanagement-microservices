/** Runtime configuration, set by `config.js` (loaded by the shell's index.html before the app). */
interface BmConfig {
  apiUrl?: string;
}

/**
 * Base URL of the backend APIs (`/authors`, `/books` are appended), read at start-up from `config.js`:
 * - dev (`shell/public/config.js`): `/api`, same origin; the dev server forwards it (proxy.conf.json).
 * - docker: the MFE is served from its own origin (the shell's nginx), not behind the API gateway, so `config.js`
 *   is written at container start from `BM_API_URL` (e.g. `http://localhost:4200/api`); the gateway (Traefik)
 *   answers CORS.
 * Defaults to `/api` without `config.js` (a remote's standalone dev app, tests).
 * Remotes run in the shell's window and share this module (singleton), so they see the same value.
 */
export const API_URL: string = (
  (globalThis as { __BM_CONFIG__?: BmConfig }).__BM_CONFIG__?.apiUrl || '/api'
).replace(/\/+$/, '');
