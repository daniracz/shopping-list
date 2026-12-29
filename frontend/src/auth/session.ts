// The signed-in session. Tokens come from the backend's /api/auth endpoints (which talk to Keycloak) and are
// kept in localStorage so the installed PWA still knows who you are when it starts offline. The password is
// only ever sent to the backend, never stored.

import { config } from '../config.ts'

const API_URL = config.apiUrl
const KEY = 'session'
/** Refresh a little before expiry so a request never leaves with a token that dies in flight. */
const REFRESH_MARGIN_MS = 30_000

export interface SessionUser {
  id: string
  name: string
  email: string | null
}

export interface Session {
  accessToken: string
  refreshToken: string
  expiresAt: number // epoch ms
  user: SessionUser
}

interface Tokens {
  accessToken: string
  refreshToken: string
  expiresIn: number // seconds
}

export class AuthError extends Error {
  readonly status: number

  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

let current = read()
let refreshing: Promise<Session | undefined> | undefined
const listeners = new Set<() => void>()

function read(): Session | undefined {
  try {
    const stored = localStorage.getItem(KEY)
    return stored ? (JSON.parse(stored) as Session) : undefined
  } catch {
    return undefined
  }
}

function store(session: Session | undefined) {
  current = session
  try {
    if (session) localStorage.setItem(KEY, JSON.stringify(session))
    else localStorage.removeItem(KEY)
  } catch {
    // Storage unavailable (private mode): the session lasts as long as this tab.
  }
  listeners.forEach((listener) => listener())
}

// Signing in or out in another tab applies here too.
window.addEventListener('storage', (event) => {
  if (event.key !== KEY) return
  current = read()
  listeners.forEach((listener) => listener())
})

export const getSession = () => current

export function subscribe(listener: () => void): () => void {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

export const signIn = (username: string, password: string) =>
  startSession('login', { username, password }, 'Sign-in failed. Try again.')

export interface Registration {
  username: string
  email: string
  firstName: string
  lastName: string
  password: string
}

/** Creates the account (the backend registers it with Keycloak) and signs straight in. */
export const register = (details: Registration) =>
  startSession('register', details, "Couldn't create your account. Try again.")

async function startSession(path: string, body: unknown, fallbackMessage: string): Promise<void> {
  let response: Response
  try {
    response = await post(path, body)
  } catch {
    throw new AuthError(0, "Can't reach the server. Check your connection and try again.")
  }
  if (!response.ok) throw new AuthError(response.status, await problemDetail(response, fallbackMessage))
  store(toSession((await response.json()) as Tokens))
}

/** Signs out here immediately; ending the Keycloak session is best effort (it may be offline). */
export function signOut() {
  const session = current
  store(undefined)
  if (session) post('logout', { refreshToken: session.refreshToken }).catch(() => undefined)
}

/** An access token that is good for at least a little while, or undefined when signed out. */
export async function accessToken(): Promise<string | undefined> {
  if (!current) return undefined
  if (current.expiresAt - REFRESH_MARGIN_MS > Date.now()) return current.accessToken
  return (await refresh())?.accessToken
}

/**
 * Trades the refresh token for new tokens; concurrent callers share one request. Signs out when the server
 * says the session is over, but keeps it through network or server trouble so offline use still works.
 */
export function refresh(): Promise<Session | undefined> {
  const session = current
  if (!session) return Promise.resolve(undefined)
  refreshing ??= (async () => {
    try {
      const response = await post('refresh', { refreshToken: session.refreshToken })
      if (response.ok) {
        const renewed = toSession((await response.json()) as Tokens)
        store(renewed)
        return renewed
      }
      if (response.status === 401) {
        store(undefined)
        return undefined
      }
      return session
    } catch {
      return session
    } finally {
      refreshing = undefined
    }
  })()
  return refreshing
}

function post(path: string, body: unknown): Promise<Response> {
  return fetch(`${API_URL}/api/auth/${path}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  })
}

async function problemDetail(response: Response, fallbackMessage: string): Promise<string> {
  const problem = (await response.json().catch(() => undefined)) as { detail?: string } | undefined
  return problem?.detail ?? fallbackMessage
}

function toSession(tokens: Tokens): Session {
  const claims = decodeClaims(tokens.accessToken)
  return {
    accessToken: tokens.accessToken,
    refreshToken: tokens.refreshToken,
    expiresAt: Date.now() + tokens.expiresIn * 1000,
    user: {
      id: claims.sub ?? '',
      name: claims.name ?? claims.preferred_username ?? claims.email ?? 'You',
      email: claims.email ?? null,
    },
  }
}

/** Reads who the token is for, for display only — the backend is what verifies it. */
function decodeClaims(jwt: string): Record<string, string | undefined> {
  const base64 = jwt.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')
  const bytes = Uint8Array.from(atob(base64), (char) => char.charCodeAt(0))
  return JSON.parse(new TextDecoder().decode(bytes)) as Record<string, string | undefined>
}
