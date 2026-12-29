import { useEffect, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { errorMessage } from '../api/client.ts'
import { acceptInvite, type InvitePreview, previewInvite } from '../api/households.ts'
import { Avatar } from '../components/Avatar.tsx'
import { EmptyState, ErrorBanner } from '../components/States.tsx'

export default function JoinInvitePage() {
  const { token = '' } = useParams()
  const navigate = useNavigate()
  const [preview, setPreview] = useState<InvitePreview>()
  const [error, setError] = useState<string>()
  const [joining, setJoining] = useState(false)

  useEffect(() => {
    previewInvite(token).then(setPreview, (e) => setError(errorMessage(e)))
  }, [token])

  async function onJoin() {
    setJoining(true)
    setError(undefined)
    try {
      const household = await acceptInvite(token)
      navigate(`/households/${household.id}`, { replace: true })
    } catch (e) {
      setError(errorMessage(e))
      setJoining(false)
    }
  }

  if (!preview) {
    return (
      <div className="page">
        {error ? (
          <EmptyState icon="link" title="This invite can't be used">
            <p>{error}</p>
            <p className="small-text">Ask whoever invited you for a new link.</p>
            <Link to="/">Go to your households</Link>
          </EmptyState>
        ) : (
          <div className="invite-card" aria-busy="true">
            <span className="skeleton avatar-lg" />
            <span className="skeleton" style={{ width: '60%', height: '1.25rem' }} />
            <span className="skeleton" style={{ width: '80%' }} />
            <span className="visually-hidden">Loading invite…</span>
          </div>
        )}
      </div>
    )
  }

  if (preview.alreadyMember) {
    return (
      <div className="page">
        <div className="invite-card">
          <Avatar name={preview.householdName} seed={preview.householdId} size="lg" />
          <h2>You're already in {preview.householdName}</h2>
          <div className="invite-actions">
            <Link to={`/households/${preview.householdId}`}>Open household</Link>
          </div>
        </div>
      </div>
    )
  }

  return (
    <div className="page">
      <div className="invite-card">
        <Avatar name={preview.householdName} seed={preview.householdId} size="lg" />
        <h2>Join {preview.householdName}</h2>
        <p>
          <strong>{preview.invitedBy}</strong> invited you to share shopping lists. You'll see and edit every list in
          this household.
        </p>
        {error && <ErrorBanner message={error} />}
        <div className="invite-actions">
          <button className="block" disabled={joining} onClick={() => void onJoin()}>
            {joining ? 'Joining…' : 'Join household'}
          </button>
          <Link className="small-text" to="/">
            Not now
          </Link>
        </div>
      </div>
    </div>
  )
}
