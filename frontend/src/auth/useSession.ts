import { useSyncExternalStore } from 'react'
import { getSession, subscribe } from './session.ts'

/** The current session (undefined when signed out); re-renders on sign-in, sign-out and token refresh. */
export const useSession = () => useSyncExternalStore(subscribe, getSession)
