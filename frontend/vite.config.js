import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// In dev, /api is proxied to the Spring Boot backend (see PLAN.md, Phase 2).
// The dev server listens on all interfaces so Traefik can reach it at vite.controlplane
// (platform/vite-dev-route.yaml). Lab use only: it is not a production server.
export default defineConfig({
  plugins: [react()],
  server: {
    host: '0.0.0.0',
    port: 5173,
    strictPort: true,
    // Keep the VM's IP so direct access on :5173 still works; add vite.controlplane for Traefik.
    allowedHosts: ['vite.controlplane', '192.168.1.110'],
    proxy: {
      '/api': 'http://localhost:8080',
    },
  },
})
