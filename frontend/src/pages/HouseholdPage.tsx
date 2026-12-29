import { type FormEvent, useCallback, useEffect, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { errorMessage, isNoAccess } from '../api/client.ts'
import {
  createInvite,
  getHousehold,
  type HouseholdDetail,
  inviteUrl,
  leaveHousehold,
  type Member,
  removeMember,
} from '../api/households.ts'
import { getLists, type ListSummary, saveList } from '../api/lists.ts'
import { useSession } from '../auth/useSession.ts'
import { Avatar } from '../components/Avatar.tsx'
import { Icon } from '../components/Icon.tsx'
import { EmptyState, ErrorBanner, SkeletonGroup } from '../components/States.tsx'
import { formatDateTime, formatDay } from '../format.ts'

export default function HouseholdPage() {
  const { householdId = '' } = useParams()
  const navigate = useNavigate()
  const myId = useSession()?.user.id
  const [household, setHousehold] = useState<HouseholdDetail>()
  const [lists, setLists] = useState<ListSummary[]>([])
  const [newListName, setNewListName] = useState('')
  const [loadFailure, setLoadFailure] = useState<unknown>()
  const [error, setError] = useState<string>()
  const [invite, setInvite] = useState<{ url: string; expiresAt: string }>()
  const [copied, setCopied] = useState(false)
  const [busy, setBusy] = useState(false)

  const load = useCallback(
    () =>
      Promise.all([getHousehold(householdId), getLists(householdId)]).then(([h, l]) => {
        setHousehold(h)
        setLists(l)
      }, setLoadFailure),
    [householdId],
  )

  const retry = () => {
    setLoadFailure(undefined)
    void load()
  }

  useEffect(() => {
    void load()
  }, [load])

  async function run(action: () => Promise<void>) {
    setBusy(true)
    setError(undefined)
    try {
      await action()
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  const onCreateList = (event: FormEvent) => {
    event.preventDefault()
    const name = newListName.trim()
    if (!name) return
    void run(async () => {
      const created = await saveList(householdId, crypto.randomUUID(), name)
      navigate(`/lists/${created.id}`)
    })
  }

  const onCreateInvite = () =>
    run(async () => {
      const created = await createInvite(householdId)
      setInvite({ url: inviteUrl(created.token), expiresAt: created.expiresAt })
      setCopied(false)
    })

  const onCopy = async () => {
    if (!invite) return
    await navigator.clipboard.writeText(invite.url)
    setCopied(true)
  }

  const onShare = () => {
    if (!invite || !household) return
    void navigator.share({ title: 'Join my household', text: `Join "${household.name}" on Shopping List`, url: invite.url })
  }

  const onRemove = (member: Member) => {
    if (!confirm(`Remove ${member.displayName} from ${household?.name}?`)) return
    void run(async () => {
      await removeMember(householdId, member.userId)
      await load()
    })
  }

  const onLeave = () => {
    if (!household || !confirm(leaveWarning(household, myId))) return
    void run(async () => {
      await leaveHousehold(householdId)
      navigate('/', { replace: true })
    })
  }

  const back = (
    <Link className="back" to="/">
      <Icon name="chevronLeft" size={18} />
      Households
    </Link>
  )

  if (!household) {
    return (
      <div className="page">
        <div className="page-head">{back}</div>
        {loadFailure === undefined && <SkeletonGroup rows={3} />}
        {loadFailure !== undefined &&
          (isNoAccess(loadFailure) ? (
            <EmptyState icon="users" title="This household isn't available">
              <p>It may have been deleted, or you're no longer a member. Ask someone in it for a new invite link.</p>
              <Link to="/">Back to your households</Link>
            </EmptyState>
          ) : (
            <ErrorBanner message={errorMessage(loadFailure)} onRetry={retry} />
          ))}
      </div>
    )
  }

  const isOwner = household.myRole === 'OWNER'
  const memberLabel = `${household.members.length} ${household.members.length === 1 ? 'member' : 'members'}`

  return (
    <div className="page">
      <div className="page-head">
        {back}
        <h2>{household.name}</h2>
        <span className="avatar-stack">
          <span className="avatar-stack-faces">
            {household.members.slice(0, 5).map((m) => (
              <Avatar key={m.userId} name={m.displayName} seed={m.userId} size="sm" />
            ))}
          </span>
          {memberLabel}
        </span>
      </div>
      {error && <ErrorBanner message={error} />}

      <section className="section" aria-labelledby="lists-heading">
        <h3 className="section-label" id="lists-heading">
          Lists
        </h3>
        <div className="group">
          {lists.length > 0 && (
            <ul className="group-list">
              {lists.map((l) => (
                <li key={l.id}>
                  <Link className="group-row" to={`/lists/${l.id}`}>
                    <span className="row-body">
                      <span className="row-title">{l.name}</span>
                      <span className="meta">
                        <time dateTime={l.createdAt} title={`Created ${formatDateTime(l.createdAt)}`}>
                          {formatDay(l.createdAt)}
                        </time>
                        {' · '}
                        {listSummary(l)}
                      </span>
                    </span>
                    <span className="row-end">
                      {l.openCount > 0 && (
                        <span className="count-pill" aria-hidden="true">
                          {l.openCount}
                        </span>
                      )}
                      <Icon name="chevronRight" />
                    </span>
                  </Link>
                </li>
              ))}
            </ul>
          )}
          <form className="group-form" onSubmit={onCreateList}>
            <Icon name="plus" />
            <label className="visually-hidden" htmlFor="list-name">
              New list name
            </label>
            <input
              id="list-name"
              placeholder={lists.length ? 'New list' : 'Create your first list, e.g. Groceries'}
              maxLength={100}
              autoComplete="off"
              value={newListName}
              onChange={(e) => setNewListName(e.target.value)}
            />
            {newListName.trim() && (
              <button type="submit" className="small" disabled={busy}>
                Create
              </button>
            )}
          </form>
        </div>
      </section>

      <section className="section" aria-labelledby="members-heading">
        <h3 className="section-label" id="members-heading">
          Members
        </h3>
        <div className="group">
          <ul className="group-list">
            {household.members.map((m) => (
              <li key={m.userId} className="group-row">
                <Avatar name={m.displayName} seed={m.userId} />
                <span className="row-body">
                  <span className="row-title">
                    {m.displayName}
                    {m.userId === myId && <span className="muted"> (you)</span>}
                  </span>
                </span>
                <span className="row-end">
                  {m.role === 'OWNER' && <span className="badge">Owner</span>}
                  {isOwner && m.userId !== myId && (
                    <button
                      className="danger small"
                      disabled={busy}
                      onClick={() => onRemove(m)}
                      aria-label={`Remove ${m.displayName}`}
                    >
                      Remove
                    </button>
                  )}
                </span>
              </li>
            ))}
          </ul>
          <div className="invite-box">
            {invite ? (
              <>
                <div className="invite-link">
                  <label className="visually-hidden" htmlFor="invite-url">
                    Invite link
                  </label>
                  <input id="invite-url" readOnly value={invite.url} onFocus={(e) => e.target.select()} />
                  <button onClick={() => void onCopy()} aria-live="polite">
                    <Icon name={copied ? 'check' : 'copy'} size={18} />
                    {copied ? 'Copied' : 'Copy link'}
                  </button>
                  {'share' in navigator && (
                    <button className="secondary" onClick={onShare}>
                      <Icon name="share" size={18} />
                      Share
                    </button>
                  )}
                </div>
                <p className="muted small-text">
                  Works once and expires {new Date(invite.expiresAt).toLocaleDateString()}. Make a new link for each
                  person.
                </p>
              </>
            ) : (
              <>
                <p className="muted small-text">
                  Shopping with someone else? Send them a link and they'll see the same lists.
                </p>
                <button className="secondary" disabled={busy} onClick={() => void onCreateInvite()}>
                  <Icon name="link" size={18} />
                  Create invite link
                </button>
              </>
            )}
          </div>
        </div>
      </section>

      <div className="danger-zone">
        <button className="danger small" disabled={busy} onClick={onLeave}>
          <Icon name="logout" size={18} />
          Leave household
        </button>
      </div>
    </div>
  )
}

function listSummary(list: ListSummary): string {
  const bought = list.totalCount - list.openCount
  if (list.totalCount === 0) return 'Empty'
  if (list.openCount === 0) return `All ${bought} bought`
  return bought > 0 ? `${list.openCount} to buy · ${bought} bought` : `${list.openCount} to buy`
}

function leaveWarning(household: HouseholdDetail, myId: string | undefined): string {
  const others = household.members.filter((m) => m.userId !== myId)
  if (others.length === 0) return `You're the last member. Leaving deletes "${household.name}" and all its lists.`
  if (household.myRole === 'OWNER') return `Leave "${household.name}"? ${others[0].displayName} will become the owner.`
  return `Leave "${household.name}"?`
}
