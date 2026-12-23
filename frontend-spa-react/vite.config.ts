/// <reference types="vitest/config" />
import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

const authorService = 'http://localhost:8081';
const publicationService = 'http://localhost:8082';
const servicesProxy: Record<string, string> = {
  '/api/authors': authorService,
  '/api/admin/authors': authorService,
  '/api/books': publicationService,
  '/api/admin/books': publicationService,
};
const gatewayProxy: Record<string, string> = { '/api': 'http://localhost:4280' };

/**
 * Dev server on :4200 like frontend-spa (run one of the two at a time), proxying the APIs to the services started
 * with `./mvnw -pl <service> spring-boot:run`; the production build goes to dist/ (served by nginx, see Dockerfile).
 *
 * Mode `gateway` (`npm run start:gateway`): proxies them to docker compose's API gateway (Traefik) instead, started with
 * BM_HTTP_PORT=4280 since its default port is this dev server's.
 */
export default defineConfig(({ mode }) => ({
  plugins: [react()],
  server: {
    port: 4200,
    strictPort: true,
    proxy: mode === 'gateway' ? gatewayProxy : servicesProxy,
  },
  build: {
    outDir: 'dist',
    // MUI is big: one vendor chunk per library family, pages are lazy chunks of their own
    rolldownOptions: {
      output: {
        advancedChunks: {
          groups: [
            { name: 'react', test: /node_modules[\\/](react|react-dom|react-router|scheduler)[\\/]/ },
            { name: 'mui', test: /node_modules[\\/](@mui|@emotion)[\\/]/ },
          ],
        },
      },
    },
  },
  test: {
    environment: 'jsdom',
    globals: true,
    setupFiles: ['./src/test/setup.ts'],
    css: false,
    restoreMocks: true,
    testTimeout: 20000,
  },
}));
