/// <reference types="vitest/config" />
import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

const authorService = 'http://localhost:8081';
const publicationService = 'http://localhost:8082';

/**
 * Dev server on :4200 like frontend-spa (run one of the two at a time), proxying the APIs to the services started
 * with `./mvnw -pl <service> spring-boot:run`; the production build goes to dist/ (served by nginx, see Dockerfile).
 */
export default defineConfig({
  plugins: [react()],
  server: {
    port: 4200,
    strictPort: true,
    proxy: {
      '/api/authors': authorService,
      '/api/admin/authors': authorService,
      '/api/books': publicationService,
      '/api/admin/books': publicationService,
    },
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
});
