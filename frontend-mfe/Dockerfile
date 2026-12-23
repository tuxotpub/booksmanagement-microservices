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

# ---- Remote: static files only; the shell's nginx proxies /mfe/<name>/ to it (no own host port) ----
FROM nginx:1.29-alpine AS authors
COPY docker/nginx-remote.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist/authors/browser /usr/share/nginx/html
EXPOSE 80

FROM nginx:1.29-alpine AS publications
COPY docker/nginx-remote.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist/publications/browser /usr/share/nginx/html
EXPOSE 80

# ---- Shell (host): static files + proxy to the remotes, on its own host port, outside the API gateway ----
FROM nginx:1.29-alpine AS shell
# a template: the base image's entrypoint renders it to conf.d/default.conf with the variables below
COPY docker/nginx-shell.conf.template /etc/nginx/templates/default.conf.template
COPY --from=build /app/dist/shell/browser /usr/share/nginx/html
# The remotes are served under /mfe/<name>/ by the shell's nginx (proxied to their containers), not on localhost:420x.
COPY docker/federation.manifest.json /usr/share/nginx/html/federation.manifest.json
# bm-config.py writes config.js (API base URL, Keycloak) from BM_API_URL/BM_AUTH_URL at container start; the APIs are on another
# origin (compose sets BM_API_URL to the application's gateway). The html dir must be writable for it.
RUN apk add --no-cache python3
COPY --chmod=755 docker/bm-config.py /usr/local/bin/bm-config.py
# setting ENTRYPOINT resets the base image's CMD: repeat it
ENTRYPOINT ["/usr/local/bin/bm-config.py", "/docker-entrypoint.sh"]
CMD ["nginx", "-g", "daemon off;"]
ENV BM_API_URL=/api
# nginx-shell.conf.template: where the shell's nginx reaches the remotes (Kubernetes: fully qualified names, nginx ignores
# resolv.conf's search domains), and the base image's switch that sets NGINX_LOCAL_RESOLVERS from resolv.conf
ENV BM_AUTHORS_MFE_URL=http://authors-mfe \
    BM_PUBLICATIONS_MFE_URL=http://publications-mfe \
    NGINX_ENTRYPOINT_LOCAL_RESOLVERS=1
EXPOSE 80
