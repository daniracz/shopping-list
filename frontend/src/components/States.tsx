import type { ReactNode } from 'react'
import { Icon, type IconName } from './Icon.tsx'

/** Placeholder rows shaped like the content they stand in for, so the layout doesn't jump on load. */
export function SkeletonGroup({ rows = 3 }: { rows?: number }) {
  return (
    <div className="group skeleton-group" aria-busy="true">
      <span className="visually-hidden">Loading…</span>
      {Array.from({ length: rows }, (_, i) => (
        <div key={i} className="group-row" aria-hidden="true">
          <span className="skeleton skeleton-avatar" />
          <span className="skeleton-lines">
            <span className="skeleton" style={{ width: `${60 - i * 12}%` }} />
            <span className="skeleton skeleton-short" />
          </span>
        </div>
      ))}
    </div>
  )
}

export function ErrorBanner({ message, onRetry }: { message: string; onRetry?: () => void }) {
  return (
    <div className="banner banner-error" role="alert">
      <Icon name="alert" size={18} />
      <span className="banner-text">{message}</span>
      {onRetry && (
        <button type="button" className="ghost small" onClick={onRetry}>
          Try again
        </button>
      )}
    </div>
  )
}

interface EmptyStateProps {
  icon: IconName
  title: string
  children?: ReactNode
}

export function EmptyState({ icon, title, children }: EmptyStateProps) {
  return (
    <div className="empty-state">
      <span className="empty-icon">
        <Icon name={icon} size={28} />
      </span>
      <p className="empty-title">{title}</p>
      {children}
    </div>
  )
}
