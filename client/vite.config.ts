import react from '@vitejs/plugin-react';
import { defineConfig, loadEnv } from 'vite';

// During development the client runs on http://localhost:5173 and forwards the
// REST requests (/api) and the Socket.io connection (/socket.io) to the server,
// so both run on one address and the server needs no CORS settings.
// Another server address can be set in client/.env: VITE_SERVER_URL=http://localhost:4000
export default defineConfig(({ mode }) => {
  const server = loadEnv(mode, process.cwd(), '').VITE_SERVER_URL || 'http://localhost:3000';
  return {
    plugins: [react()],
    server: {
      port: 5173,
      proxy: {
        '/api': { target: server, changeOrigin: true },
        '/socket.io': { target: server, ws: true, changeOrigin: true },
      },
    },
  };
});
