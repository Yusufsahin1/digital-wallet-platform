import { useState } from 'react'
import type { Labels } from '../copy'
import { useAuth } from '../hooks/useAuth'

export function Profile({ text }: { text: Labels }) {
  const { session, signOut, retryProfile } = useAuth()
  const [retrying, setRetrying] = useState(false)
  const [logoutState, setLogoutState] = useState<'idle' | 'pending' | 'failed'>('idle')
  if (session.status !== 'authenticated') return null
  const { profile } = session

  async function handleRetry() {
    setRetrying(true)
    await retryProfile()
    setRetrying(false)
  }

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
        {typeof profile === 'object' ? (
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
        ) : (
          <div role="alert">
            <p className="error">{text[profile]}</p>
            {profile === 'profileFailed' && (
              <button className="mt-3 underline" disabled={retrying} onClick={handleRetry}>
                {retrying ? text.loadingProfile : text.retry}
              </button>
            )}
          </div>
        )}
      </div>
      <button className="primary disabled:opacity-70" onClick={handleLogout} disabled={logoutState === 'pending'}>
        {logoutState === 'pending' ? text.pending : text.signOut}
      </button>
      {logoutState === 'failed' && <p className="error mt-3" role="alert">{text.logoutFailed}</p>}
    </div>
  )
}
