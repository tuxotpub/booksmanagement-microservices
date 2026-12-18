/** Runtime configuration, set by `config.js` (loaded by index.html before the app). */
interface BmConfig {
  apiUrl?: string;
  authUrl?: string;
}

/** `window.__BM_CONFIG__`, empty without `config.js` (tests). */
export const BM_CONFIG: BmConfig = (globalThis as { __BM_CONFIG__?: BmConfig }).__BM_CONFIG__ ?? {};

/**
 * Base URL of the backend APIs (`/authors`, `/books`, `/admin/...` are appended), read at start-up from `config.js`:
 * - dev (`public/config.js`): `/api`, same origin; the dev server forwards it (vite.config.ts).
 * - docker: written at container start from `BM_API_URL`; default `/api`: the app is served behind the API gateway
 *   (Traefik), same origin as the APIs.
 * Defaults to `/api` without `config.js` (tests).
 */
export const API_URL: string = (BM_CONFIG.apiUrl || '/api').replace(/\/+$/, '');
