import { accessToken, refresh } from '../auth/session.ts'

import { config } from '../config.ts'

const API_URL = config.apiUrl

export class ApiError extends Error {
  readonly status: number

  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

export async function api<T>(path: string, init: RequestInit = {}): Promise<T> {
  let response = await send(path, init, await accessToken())
  if (response.status === 401) {
    // Token rejected (revoked, or the clock is off): refresh once and retry. Refresh signs out when the
    // session is over, which brings up the login page.
    const renewed = await refresh()
    if (renewed) response = await send(path, init, renewed.accessToken)
  }
  if (!response.ok) {
    // The backend answers errors with RFC 9457 problem details; prefer its human-readable detail.
    const problem = (await response.json().catch(() => undefined)) as { detail?: string } | undefined
    throw new ApiError(response.status, problem?.detail ?? `${init.method ?? 'GET'} ${path} failed: ${response.status}`)
  }
  return response.status === 204 ? (undefined as T) : response.json()
}

function send(path: string, init: RequestInit, token: string | undefined): Promise<Response> {
  return fetch(`${API_URL}${path}`, {
    ...init,
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...init.headers,
    },
  })
}

/** The backend answers 404 for things you can't see (not a member) and 403 for things you can't do. */
export const isNoAccess = (error: unknown) =>
  error instanceof ApiError && (error.status === 404 || error.status === 403)

export function errorMessage(error: unknown): string {
  return error instanceof Error ? error.message : 'Something went wrong'
}

export interface Me {
  id: string
  displayName: string
  email: string | null
}

export const getMe = () => api<Me>('/api/me')
