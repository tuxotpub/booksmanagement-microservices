# The web UI (build context: frontend-spa/): docker build -t bm/frontend-spa .   (docker compose builds it)

# ---- Build stage ----
FROM node:24-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npx ng build

# ---- Runtime: static files only, behind the API gateway (Traefik: security headers, gzip) ----
FROM nginx:1.29-alpine
COPY docker/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist/books-manager/browser /usr/share/nginx/html
# bm-config.py writes config.js (API base URL, Keycloak) from BM_API_URL/BM_AUTH_URL at container start (replacing the dev one).
# Default /api: the APIs are on the same origin (the gateway). The html dir must be writable for it.
RUN apk add --no-cache python3
COPY --chmod=755 docker/bm-config.py /usr/local/bin/bm-config.py
# setting ENTRYPOINT resets the base image's CMD: repeat it
ENTRYPOINT ["/usr/local/bin/bm-config.py", "/docker-entrypoint.sh"]
CMD ["nginx", "-g", "daemon off;"]
ENV BM_API_URL=/api
EXPOSE 80
