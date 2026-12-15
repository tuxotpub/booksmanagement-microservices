// Runtime configuration (see @bm/shared api.ts and the shell's core/auth/keycloak-session.ts). Dev: same origin,
// the dev server proxies /api; Keycloak of docker compose on :8180.
// The docker image overwrites this file at container start from BM_API_URL/BM_AUTH_URL (docker/bm-config.py).
window.__BM_CONFIG__ = { apiUrl: '/api', authUrl: 'http://localhost:8180' };
