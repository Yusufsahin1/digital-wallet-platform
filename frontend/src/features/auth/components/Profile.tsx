import { useEffect, useState } from 'react'
import type { Labels } from '../copy'
import { useAuth } from '../hooks/useAuth'
import { AuthError, getProfile } from '../services/authApi'
import type { UserProfile } from '../types/auth'

export function Profile({ text }: { text: Labels }) {
  const { session, signOut, expireSession } = useAuth()
  const accessToken = session.status === 'authenticated' ? session.accessToken : undefined
  const [profile, setProfile] = useState<UserProfile>()
  const [error, setError] = useState<'profileFailed' | 'forbidden'>()
  const [attempt, setAttempt] = useState(0)
  const [logoutState, setLogoutState] = useState<'idle' | 'pending' | 'failed'>('idle')

  useEffect(() => {
    if (!accessToken) return
    const controller = new AbortController()
    setError(undefined)
    setProfile(undefined)
    getProfile(accessToken, controller.signal).then(user => {
      if (!controller.signal.aborted) setProfile(user)
    }).catch(error => {
      if (controller.signal.aborted) return
      if (error instanceof AuthError && error.status === 401) expireSession(accessToken)
      else setError(error instanceof AuthError && error.status === 403 ? 'forbidden' : 'profileFailed')
    })
    return () => controller.abort()
  }, [accessToken, attempt, expireSession])

  async function handleLogout() {
    if (logoutState === 'pending') return
    setLogoutState('pending')
    try {
      await signOut()
    } catch {
      setLogoutState('failed')
    }
  }

  return (
    <div className="w-full max-w-[400px]">
      <h1>{text.profile}</h1>
      <div className="my-8">
        {profile ? (
          <dl className="divide-y divide-[var(--line)] border-y border-[var(--line)]">
            {[
              [text.email, profile.email],
              [text.role, text[profile.role]],
              [text.accountStatus, text[profile.status]],
              [text.userId, profile.id],
            ].map(([label, value]) => (
              <div key={label} className="py-3">
                <dt className="text-sm text-[var(--secondary)]">{label}</dt>
                <dd className="mt-1 font-medium break-all">{value}</dd>
              </div>
            ))}
          </dl>
        ) : error ? (
          <div role="alert">
            <p className="error">{text[error]}</p>
            {error === 'profileFailed' && (
              <button className="mt-3 underline" onClick={() => setAttempt(count => count + 1)}>{text.retry}</button>
            )}
          </div>
        ) : <p role="status">{text.loadingProfile}</p>}
      </div>
      <button className="primary disabled:opacity-70" onClick={handleLogout} disabled={logoutState === 'pending'}>
        {logoutState === 'pending' ? text.pending : text.signOut}
      </button>
      {logoutState === 'failed' && <p className="error mt-3" role="alert">{text.logoutFailed}</p>}
    </div>
  )
}
