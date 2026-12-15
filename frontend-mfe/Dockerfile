# One image per micro-frontend, built from this workspace (build context: frontend-mfe/):
#   docker build --target shell .   |   --target authors   |   --target publications
# docker compose (../docker-compose.yaml) builds all three.

# ---- Build stage: one npm ci, all three apps ----
FROM node:24-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npx ng build authors && npx ng build publications && npx ng build shell

# ---- Remote: static files only; the MFE's Traefik routes /mfe/<name>/ to it (no own host port) ----
FROM nginx:1.29-alpine AS authors
COPY docker/nginx-remote.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist/authors/browser /usr/share/nginx/html
EXPOSE 80

FROM nginx:1.29-alpine AS publications
COPY docker/nginx-remote.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist/publications/browser /usr/share/nginx/html
EXPOSE 80

# ---- Shell (host): static files only, behind the micro-frontends' own Traefik (docker-compose.mfe.yaml) ----
FROM nginx:1.29-alpine AS shell
COPY docker/nginx-shell.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist/shell/browser /usr/share/nginx/html
# The remotes are served under /mfe/<name>/ by the MFE's Traefik (routed to their containers), not on localhost:420x.
COPY docker/federation.manifest.json /usr/share/nginx/html/federation.manifest.json
# bm-config.py writes config.js (API base URL, Keycloak) from BM_API_URL/BM_AUTH_URL at container start; the APIs are on another
# origin (compose sets BM_API_URL to the application's gateway). The html dir must be writable for it.
RUN apk add --no-cache python3
COPY --chmod=755 docker/bm-config.py /usr/local/bin/bm-config.py
# setting ENTRYPOINT resets the base image's CMD: repeat it
ENTRYPOINT ["/usr/local/bin/bm-config.py", "/docker-entrypoint.sh"]
CMD ["nginx", "-g", "daemon off;"]
ENV BM_API_URL=/api
EXPOSE 80
