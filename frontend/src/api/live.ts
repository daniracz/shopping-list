import { accessToken } from '../auth/session.ts'
import { config } from '../config.ts'
import type { Item } from './lists.ts'

// Live updates for one open list over a WebSocket. Writes still go through the REST API; the socket
// only brings other people's committed changes in. Protocol and close codes: backend LiveListHandler.

export type LiveEvent =
  | { type: 'item.saved'; item: Item }
  | { type: 'item.deleted'; itemId: string }
  | { type: 'items.cleared' }
  | { type: 'list.renamed'; name: string }
  | { type: 'list.deleted' }

export type LiveStatus = 'connecting' | 'live' | 'reconnecting'

interface WatchHandlers {
  onEvent: (event: LiveEvent) => void
  /** Subscribed, including after every reconnect: reload, since changes may have been missed meanwhile. */
  onSync: () => void
  onStatus: (status: LiveStatus) => void
  /** The server says this user can't see the list (any more). No reconnect follows. */
  onNoAccess: () => void
}

// Relative to the page when the API is on the app's own origin.
const LIVE_URL = new URL('/api/live', config.apiUrl || location.origin).href.replace(/^http/, 'ws')
const NO_ACCESS = 4004
const MAX_RETRY_MS = 30_000

/** Starts watching a list; returns a function that stops. */
export function watchList(listId: string, handlers: WatchHandlers): () => void {
  let socket: WebSocket | undefined
  let retryTimer: ReturnType<typeof setTimeout> | undefined
  let failures = 0
  let stopped = false

  function connect() {
    clearTimeout(retryTimer)
    if (stopped || socket) return
    handlers.onStatus(failures === 0 ? 'connecting' : 'reconnecting')
    const ws = new WebSocket(LIVE_URL)
    socket = ws
    // Browsers can't set headers on a WebSocket, so the token travels in the first message.
    ws.onopen = () =>
      void accessToken().then((token) => {
        if (ws.readyState === WebSocket.OPEN) ws.send(JSON.stringify({ type: 'subscribe', token: token ?? '', listId }))
      })
    ws.onmessage = (message) => {
      const data = JSON.parse(message.data as string) as LiveEvent | { type: 'subscribed' }
      if (data.type === 'subscribed') {
        failures = 0
        handlers.onStatus('live')
        handlers.onSync()
      } else {
        handlers.onEvent(data)
      }
    }
    ws.onclose = (event) => {
      socket = undefined
      if (stopped) return
      if (event.code === NO_ACCESS) {
        handlers.onNoAccess()
        return
      }
      // Anything else — network drop, server restart, expired token (4001; oidc-client renews it in the
      // background) — retry with jittered exponential backoff.
      handlers.onStatus('reconnecting')
      const delay = Math.min(MAX_RETRY_MS, 1000 * 2 ** failures) * (0.5 + Math.random() / 2)
      failures++
      retryTimer = setTimeout(connect, delay)
    }
  }

  // Phones freeze background tabs and drop their sockets; catch up as soon as the user is back.
  function onResume() {
    if (document.visibilityState !== 'visible') return
    if (socket?.readyState === WebSocket.OPEN) handlers.onSync()
    else connect()
  }

  connect()
  document.addEventListener('visibilitychange', onResume)
  window.addEventListener('online', onResume)

  return () => {
    stopped = true
    clearTimeout(retryTimer)
    document.removeEventListener('visibilitychange', onResume)
    window.removeEventListener('online', onResume)
    socket?.close(1000)
  }
}
