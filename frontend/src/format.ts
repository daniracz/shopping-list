// Dates as people say them: recent days by name, older ones as a short date. Uses the browser's locale,
// like the rest of the app's dates.

const DAY_MS = 86_400_000

/** "Today", "Yesterday", "Monday" (within a week), "26 Dec", or "26 Dec 2025" for another year. */
export function formatDay(iso: string, now = new Date()): string {
  const date = new Date(iso)
  const daysAgo = Math.round((startOfDay(now) - startOfDay(date)) / DAY_MS) // round: DST days aren't 24h
  if (daysAgo === 0) return 'Today'
  if (daysAgo === 1) return 'Yesterday'
  if (daysAgo > 1 && daysAgo < 7) return date.toLocaleDateString(undefined, { weekday: 'long' })
  return date.toLocaleDateString(undefined, {
    day: 'numeric',
    month: 'short',
    ...(date.getFullYear() !== now.getFullYear() && { year: 'numeric' }),
  })
}

/** Full date and time, for tooltips behind a short date. */
export const formatDateTime = (iso: string) =>
  new Date(iso).toLocaleString(undefined, { dateStyle: 'full', timeStyle: 'short' })

function startOfDay(date: Date): number {
  return new Date(date.getFullYear(), date.getMonth(), date.getDate()).getTime()
}
