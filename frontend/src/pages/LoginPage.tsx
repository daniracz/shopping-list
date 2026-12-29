import { type FormEvent, useRef, useState } from 'react'
import { useLocation } from 'react-router'
import { AuthError, signIn } from '../auth/session.ts'
import { BrandMark, Icon } from '../components/Icon.tsx'
import { ErrorBanner } from '../components/States.tsx'
import { config } from '../config.ts'
import RegisterPage from './RegisterPage.tsx'

const KEYCLOAK = config.oidcAuthority
const WEB_CLIENT = config.oidcClientId

/** Rendered in place of any page while signed out, so after signing in you're already where you were headed. */
export default function LoginPage() {
  const isInvite = useLocation().pathname.startsWith('/invite/')
  const [registering, setRegistering] = useState(false)
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [showPassword, setShowPassword] = useState(false)
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<AuthError>()
  const passwordInput = useRef<HTMLInputElement>(null)

  async function onSubmit(event: FormEvent) {
    event.preventDefault()
    setSubmitting(true)
    setError(undefined)
    try {
      await signIn(username.trim(), password)
      // Signed in: App swaps this page for the one at the current URL.
    } catch (e) {
      setError(e instanceof AuthError ? e : new AuthError(0, 'Sign-in failed. Try again.'))
      setSubmitting(false)
      setPassword('')
      passwordInput.current?.focus()
    }
  }

  if (registering) return <RegisterPage onSignIn={() => setRegistering(false)} />

  return (
    <main className="splash">
      <div className="splash-card">
        <BrandMark size={64} />
        <h1>{isInvite ? "You're invited" : 'Shopping List'}</h1>
        <p className="lead">
          {isInvite
            ? 'Sign in to join the household that invited you.'
            : 'One list for the whole household — add from home, tick off in the store.'}
        </p>

        {error && (
          <div className="login-error">
            <ErrorBanner message={error.message} />
            {error.status === 403 && <a href={`${KEYCLOAK}/account`}>Finish setting up your account</a>}
          </div>
        )}

        <form className="login-form" onSubmit={(e) => void onSubmit(e)}>
          <div className="field">
            <label htmlFor="username">Username or email</label>
            <input
              id="username"
              autoComplete="username"
              autoCapitalize="none"
              autoCorrect="off"
              spellCheck={false}
              autoFocus
              maxLength={255}
              value={username}
              onChange={(e) => setUsername(e.target.value)}
            />
          </div>
          <div className="field">
            <div className="field-label">
              <label htmlFor="password">Password</label>
              <a href={`${KEYCLOAK}/login-actions/reset-credentials?client_id=${WEB_CLIENT}`}>Forgot password?</a>
            </div>
            <div className="password-field">
              <input
                id="password"
                ref={passwordInput}
                type={showPassword ? 'text' : 'password'}
                autoComplete="current-password"
                maxLength={1024}
                value={password}
                onChange={(e) => setPassword(e.target.value)}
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
          </div>
          <button type="submit" className="block" disabled={submitting || !username.trim() || !password}>
            {submitting ? 'Signing in…' : 'Sign in'}
          </button>
        </form>

        <p className="small-text">
          New here?{' '}
          <button type="button" className="link-button" onClick={() => setRegistering(true)}>
            Create an account
          </button>
        </p>
      </div>
    </main>
  )
}
