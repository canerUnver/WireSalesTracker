import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// In development `/api` goes to the Spring Boot backend, so no CORS setup is needed.
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    // APP_API_URL overrides the target, e.g. when port 8080 is taken by another program.
    proxy: { '/api': { target: process.env.APP_API_URL || 'http://localhost:8080', changeOrigin: true } },
  },
  test: {
    environment: 'jsdom',
    globals: true,
    setupFiles: ['./src/test/setup.js'],
    css: false,
  },
});
