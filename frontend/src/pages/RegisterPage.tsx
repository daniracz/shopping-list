import { type ChangeEvent, type FormEvent, useState } from 'react'
import { useLocation } from 'react-router'
import { AuthError, register, type Registration } from '../auth/session.ts'
import { BrandMark, Icon } from '../components/Icon.tsx'
import { ErrorBanner } from '../components/States.tsx'

/** The backend enforces the same minimum (the realm has no password policy of its own). */
const MIN_PASSWORD_LENGTH = 8

const EMPTY: Registration = { firstName: '', lastName: '', email: '', username: '', password: '' }

/**
 * In-app sign-up (F-29). LoginPage shows it in place of the sign-in form rather than on its own route, so the
 * URL you arrived on (an invite, say) is still there once the account exists and you're signed in.
 */
export default function RegisterPage({ onSignIn }: { onSignIn: () => void }) {
  const isInvite = useLocation().pathname.startsWith('/invite/')
  const [details, setDetails] = useState(EMPTY)
  const [showPassword, setShowPassword] = useState(false)
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string>()

  const update = (field: keyof Registration) => (event: ChangeEvent<HTMLInputElement>) =>
    setDetails((current) => ({ ...current, [field]: event.target.value }))

  const trimmed: Registration = {
    firstName: details.firstName.trim(),
    lastName: details.lastName.trim(),
    email: details.email.trim(),
    username: details.username.trim(),
    password: details.password,
  }
  const complete =
    Boolean(trimmed.firstName && trimmed.lastName && trimmed.email && trimmed.username) &&
    trimmed.password.length >= MIN_PASSWORD_LENGTH

  async function onSubmit(event: FormEvent) {
    event.preventDefault()
    setSubmitting(true)
    setError(undefined)
    try {
      await register(trimmed)
      // Registered and signed in: App swaps this page for the one at the current URL.
    } catch (e) {
      setError(e instanceof AuthError ? e.message : "Couldn't create your account. Try again.")
      setSubmitting(false)
    }
  }

  return (
    <main className="splash">
      <div className="splash-card">
        <BrandMark size={64} />
        <h1>Create your account</h1>
        <p className="lead">
          {isInvite
            ? "Once you're signed up, you'll join the household that invited you."
            : 'Share lists with everyone in your household.'}
        </p>

        {error && (
          <div className="login-error">
            <ErrorBanner message={error} />
          </div>
        )}

        <form className="login-form" onSubmit={(e) => void onSubmit(e)}>
          <div className="field-row">
            <div className="field">
              <label htmlFor="first-name">First name</label>
              <input
                id="first-name"
                autoComplete="given-name"
                autoFocus
                maxLength={255}
                value={details.firstName}
                onChange={update('firstName')}
              />
            </div>
            <div className="field">
              <label htmlFor="last-name">Last name</label>
              <input
                id="last-name"
                autoComplete="family-name"
                maxLength={255}
                value={details.lastName}
                onChange={update('lastName')}
              />
            </div>
          </div>
          <div className="field">
            <label htmlFor="email">Email</label>
            <input
              id="email"
              type="email"
              autoComplete="email"
              autoCapitalize="none"
              spellCheck={false}
              maxLength={255}
              value={details.email}
              onChange={update('email')}
            />
          </div>
          <div className="field">
            <label htmlFor="new-username">Username</label>
            <input
              id="new-username"
              autoComplete="username"
              autoCapitalize="none"
              autoCorrect="off"
              spellCheck={false}
              minLength={3}
              maxLength={255}
              value={details.username}
              onChange={update('username')}
            />
          </div>
          <div className="field">
            <label htmlFor="new-password">Password</label>
            <div className="password-field">
              <input
                id="new-password"
                type={showPassword ? 'text' : 'password'}
                autoComplete="new-password"
                aria-describedby="password-hint"
                minLength={MIN_PASSWORD_LENGTH}
                maxLength={1024}
                value={details.password}
                onChange={update('password')}
              />
              <button
                type="button"
                className="icon-button"
                aria-label={showPassword ? 'Hide password' : 'Show password'}
                aria-pressed={showPassword}
                onClick={() => setShowPassword((shown) => !shown)}
              >
                <Icon name={showPassword ? 'eyeOff' : 'eye'} />
              </button>
            </div>
            <span className="field-hint" id="password-hint">
              At least {MIN_PASSWORD_LENGTH} characters
            </span>
          </div>
          <button type="submit" className="block" disabled={submitting || !complete}>
            {submitting ? 'Creating account…' : 'Create account'}
          </button>
        </form>

        <p className="small-text">
          Already have an account?{' '}
          <button type="button" className="link-button" onClick={onSignIn}>
            Sign in
          </button>
        </p>
      </div>
    </main>
  )
}
