/// <reference types="vite/client" />
/// <reference types="vite-plugin-pwa/client" />

interface ImportMetaEnv {
  /** Dev-server only; images get these at runtime from /config.js (src/config.ts). */
  readonly VITE_API_URL?: string
  readonly VITE_OIDC_AUTHORITY?: string
  readonly VITE_OIDC_CLIENT_ID?: string
  /** major.minor.update, e.g. 1.0.12; "<major.minor>.0-dev" outside Images builds (vite.config.ts). */
  readonly VITE_APP_VERSION: string
}
