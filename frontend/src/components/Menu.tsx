import { type ReactNode, useEffect, useId, useRef, useState } from 'react'
import { Icon, type IconName } from './Icon.tsx'

export interface MenuItem {
  label: string
  icon: IconName
  onSelect: () => void
  danger?: boolean
}

interface MenuProps {
  /** Accessible name of the trigger button. */
  label: string
  /** Trigger content; defaults to a "more" icon. */
  trigger?: ReactNode
  triggerClassName?: string
  /** Optional non-interactive content above the items, e.g. who is signed in. */
  header?: ReactNode
  /** Optional non-interactive content below the items, e.g. the app version. */
  footer?: ReactNode
  items: MenuItem[]
}

/** Disclosure-style popover menu: closes on outside press, Escape, or after picking an item. */
export function Menu({ label, trigger, triggerClassName = 'icon-button', header, footer, items }: MenuProps) {
  const [open, setOpen] = useState(false)
  const root = useRef<HTMLDivElement>(null)
  const button = useRef<HTMLButtonElement>(null)
  const panelId = useId()

  useEffect(() => {
    if (!open) return
    const onPointerDown = (event: PointerEvent) => {
      if (!root.current?.contains(event.target as Node)) setOpen(false)
    }
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key !== 'Escape') return
      setOpen(false)
      button.current?.focus()
    }
    document.addEventListener('pointerdown', onPointerDown)
    document.addEventListener('keydown', onKeyDown)
    return () => {
      document.removeEventListener('pointerdown', onPointerDown)
      document.removeEventListener('keydown', onKeyDown)
    }
  }, [open])

  return (
    <div className="menu" ref={root}>
      <button
        ref={button}
        type="button"
        className={triggerClassName}
        aria-label={label}
        aria-expanded={open}
        aria-controls={panelId}
        onClick={() => setOpen((o) => !o)}
      >
        {trigger ?? <Icon name="more" />}
      </button>
      {open && (
        <div className="menu-panel" id={panelId}>
          {header && <div className="menu-header">{header}</div>}
          {items.map((item) => (
            <button
              key={item.label}
              type="button"
              className={item.danger ? 'menu-item danger' : 'menu-item'}
              onClick={() => {
                setOpen(false)
                item.onSelect()
              }}
            >
              <Icon name={item.icon} size={18} />
              {item.label}
            </button>
          ))}
          {footer && <div className="menu-footer">{footer}</div>}
        </div>
      )}
    </div>
  )
}
