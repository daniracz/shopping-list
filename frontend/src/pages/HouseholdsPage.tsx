import { type FormEvent, useCallback, useEffect, useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { errorMessage } from '../api/client.ts'
import { createHousehold, type HouseholdSummary, listHouseholds } from '../api/households.ts'
import { Avatar } from '../components/Avatar.tsx'
import { Icon } from '../components/Icon.tsx'
import { EmptyState, ErrorBanner, SkeletonGroup } from '../components/States.tsx'

export default function HouseholdsPage() {
  const navigate = useNavigate()
  const [households, setHouseholds] = useState<HouseholdSummary[]>()
  const [error, setError] = useState<string>()
  const [name, setName] = useState('')
  const [creating, setCreating] = useState(false)

  const load = useCallback(() => {
    listHouseholds().then(setHouseholds, (e) => setError(errorMessage(e)))
  }, [])

  useEffect(load, [load])

  const retry = () => {
    setError(undefined)
    load()
  }

  async function onCreate(event: FormEvent) {
    event.preventDefault()
    const trimmed = name.trim()
    if (!trimmed) return
    setCreating(true)
    try {
      const household = await createHousehold(trimmed)
      navigate(`/households/${household.id}`)
    } catch (e) {
      setError(errorMessage(e))
      setCreating(false)
    }
  }

  return (
    <div className="page">
      <h2>Households</h2>
      {error && <ErrorBanner message={error} onRetry={households ? undefined : retry} />}

      <section className="section" aria-label="Your households">
        {!households && !error && <SkeletonGroup rows={2} />}
        {households?.length === 0 && (
          <EmptyState icon="home" title="Start your first household">
            <p>A household is who you shop with — a partner, family or flatmates. Name it below, then invite them.</p>
            <p className="small-text">Got an invite link? Just open it to join.</p>
          </EmptyState>
        )}
        {households && (
          <div className="group">
            {households.length > 0 && (
              <ul className="group-list">
                {households.map((h) => (
                  <li key={h.id}>
                    <Link className="group-row" to={`/households/${h.id}`}>
                      <Avatar name={h.name} seed={h.id} />
                      <span className="row-body">
                        <span className="row-title">{h.name}</span>
                        <span className="meta">
                          {h.memberCount} {h.memberCount === 1 ? 'member' : 'members'}
                          {h.myRole === 'OWNER' && ' · Owner'}
                        </span>
                      </span>
                      <span className="row-end">
                        <Icon name="chevronRight" />
                      </span>
                    </Link>
                  </li>
                ))}
              </ul>
            )}
            <form className="group-form" onSubmit={onCreate}>
              <Icon name="plus" />
              <label className="visually-hidden" htmlFor="household-name">
                New household name
              </label>
              <input
                id="household-name"
                placeholder={households.length ? 'New household' : 'Household name, e.g. Home'}
                maxLength={100}
                autoComplete="off"
                value={name}
                onChange={(e) => setName(e.target.value)}
              />
              {name.trim() && (
                <button type="submit" className="small" disabled={creating}>
                  {creating ? 'Creating…' : 'Create'}
                </button>
              )}
            </form>
          </div>
        )}
      </section>
    </div>
  )
}
