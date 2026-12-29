// Settings that differ per environment. The image doesn't contain them: its nginx serves /config.js, which
// sets window.APP_CONFIG from the container's environment when it starts (nginx.conf.template). The dev server
// serves an empty one (vite.config.ts), so `npm run dev` uses the VITE_* values from .env.development instead.

interface RuntimeConfig {
  apiUrl?: string
  oidcAuthority?: string
  oidcClientId?: string
}

declare global {
  interface Window {
    APP_CONFIG?: RuntimeConfig
  }
}

const runtime = window.APP_CONFIG ?? {}

export const config = {
  /** Backend origin without a trailing slash; empty means the app's own origin (the ingress serves /api there). */
  apiUrl: (runtime.apiUrl || import.meta.env.VITE_API_URL || '').replace(/\/$/, ''),
  /** Keycloak realm URL, for the account and password-reset links. */
  oidcAuthority: runtime.oidcAuthority || import.meta.env.VITE_OIDC_AUTHORITY || '',
  oidcClientId: runtime.oidcClientId || import.meta.env.VITE_OIDC_CLIENT_ID || 'shopping-list-web',
}
