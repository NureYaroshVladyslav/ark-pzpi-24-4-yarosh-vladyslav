import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  server: {
    host: '127.0.0.1',
    port: 5173,
    strictPort: true,
    // Browser requests to /api/* are forwarded to local FastAPI in dev.
    proxy: { '/api': { target: 'http://127.0.0.1:8000', changeOrigin: true }, '/health': { target: 'http://127.0.0.1:8000', changeOrigin: true } },
  },
});
