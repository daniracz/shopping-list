// Initials on a tinted disc. The tint is derived from a stable id so a person keeps the same colour
// everywhere, which helps when scanning who added what.

const TINTS = 6

function tintFor(seed: string): number {
  let hash = 0
  for (const char of seed) hash = (hash * 31 + char.charCodeAt(0)) | 0
  return Math.abs(hash) % TINTS
}

function initials(name: string): string {
  const words = name.trim().split(/\s+/).filter(Boolean)
  if (words.length === 0) return '?'
  const first = words[0][0]
  const last = words.length > 1 ? words[words.length - 1][0] : ''
  return (first + last).toUpperCase()
}

interface AvatarProps {
  name: string
  seed?: string
  size?: 'sm' | 'md' | 'lg'
  /** Set when the avatar is the only thing naming the person; otherwise it is decorative. */
  label?: string
}

export function Avatar({ name, seed = name, size = 'md', label }: AvatarProps) {
  return (
    <span
      className={`avatar avatar-${size} tint-${tintFor(seed)}`}
      {...(label ? { role: 'img', 'aria-label': label, title: label } : { 'aria-hidden': true })}
    >
      {initials(name)}
    </span>
  )
}
