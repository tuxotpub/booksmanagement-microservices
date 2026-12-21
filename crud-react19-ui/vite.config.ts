import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

// The backend's CORS config only allows http://localhost:4200, so never fall back to another port.
const server = { port: 4200, strictPort: true };

export default defineConfig({
  plugins: [react()],
  server,
  preview: server,
  test: {
    environment: 'jsdom',
    setupFiles: './src/test-setup.ts',
  },
});
