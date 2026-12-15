/** Runtime configuration, set by `config.js` (loaded by index.html before the app). */
interface BmConfig {
  apiUrl?: string;
}

/**
 * Base URL of the backend APIs (`/authors`, `/books`, `/admin/...` are appended), read at start-up from `config.js`:
 * - dev (`public/config.js`): `/api`, same origin; the dev server forwards it (proxy.conf.json).
 * - docker: written at container start from `BM_API_URL`; default `/api`: the SPA is served behind the API gateway
 *   (Traefik), same origin as the APIs. Another origin works too if the gateway allows it (CORS).
 * Defaults to `/api` without `config.js` (tests).
 */
export const API_URL: string = (
  (globalThis as { __BM_CONFIG__?: BmConfig }).__BM_CONFIG__?.apiUrl || '/api'
).replace(/\/+$/, '');
