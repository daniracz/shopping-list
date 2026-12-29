import { existsSync, readFileSync } from 'node:fs'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'
import { VitePWA } from 'vite-plugin-pwa'

// Images builds pass the release version (APP_VERSION build arg → VITE_APP_VERSION, see
// .github/workflows/images.yml); any other build is a dev build of the major.minor in ../VERSION.
if (!process.env.VITE_APP_VERSION) {
  const versionFile = new URL('../VERSION', import.meta.url)
  const base = existsSync(versionFile) ? readFileSync(versionFile, 'utf8').trim() : '0.0'
  process.env.VITE_APP_VERSION = `${base}.0-dev`
}

// https://vite.dev/config/
export default defineConfig({
  plugins: [
    react(),
    VitePWA({
      registerType: 'autoUpdate',
      manifest: {
        name: 'Shopping List',
        short_name: 'Shopping',
        description: 'Shared shopping lists for your household',
        theme_color: '#2b7a4b',
        background_color: '#f7f5f0',
        display: 'standalone',
        start_url: '/',
        icons: [{ src: 'favicon.svg', sizes: 'any', type: 'image/svg+xml' }],
      },
      workbox: {
        // App shell is precached; API data lives in IndexedDB, not the SW cache.
        navigateFallback: '/index.html',
        navigateFallbackDenylist: [/^\/api\//],
        // /config.js is written by the container, not the build, so it isn't precached: keep the last copy
        // so the installed app still starts offline.
        runtimeCaching: [
          {
            urlPattern: ({ url }) => url.pathname === '/config.js',
            handler: 'NetworkFirst',
            options: { cacheName: 'runtime-config', networkTimeoutSeconds: 3 },
          },
        ],
      },
    }),
    {
      // The dev server has no runtime config; serve an empty one so src/config.ts falls back to .env.development.
      name: 'dev-runtime-config',
      apply: 'serve',
      configureServer(server) {
        server.middlewares.use('/config.js', (_req, res) => {
          res.setHeader('Content-Type', 'text/javascript')
          res.end('window.APP_CONFIG = {}\n')
        })
      },
    },
  ],
  server: { port: 5173, strictPort: true },
})
