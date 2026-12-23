#!/usr/bin/env python3
"""The image's entrypoint, before the nginx image's own /docker-entrypoint.sh (argv[1:], exec'd): writes the React SPA's
runtime configuration (read by src/shared/api.ts and src/core/auth/keycloak-session.ts), so one image works against any API origin.
  BM_API_URL   base URL of the APIs, e.g. http://localhost:4200/api (the gateway: another origin, CORS;
               default /api = same origin)
  BM_AUTH_URL  Keycloak as the browser reaches it, e.g. http://localhost:8180
"""
import os
import re
import sys

CONFIG_JS = "/usr/share/nginx/html/config.js"

api_url = os.environ.get("BM_API_URL") or "/api"
auth_url = os.environ.get("BM_AUTH_URL") or "http://localhost:8180"
# keep them plain JS string literals
if any(re.search(r'["\\<>]', value) for value in (api_url, auth_url)):
    sys.exit("bm-config.py: invalid BM_API_URL/BM_AUTH_URL")
with open(CONFIG_JS, "w", encoding="utf-8") as config:
    config.write(f'window.__BM_CONFIG__ = {{ apiUrl: "{api_url}", authUrl: "{auth_url}" }};\n')
print(f"bm-config.py: apiUrl={api_url} authUrl={auth_url}", flush=True)

if len(sys.argv) > 1:
    os.execvp(sys.argv[1], sys.argv[1:])
