import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react'
import { AuthError, getProfile, login, logout, refreshSession } from '../services/authApi'
import type { Credentials, LoginResponse } from '../types/auth'
import { AuthContext, type AuthState } from './AuthContext'

async function loadAccount(accessToken: string, expiresAt: number): Promise<AuthState> {
  try {
    const profile = await getProfile(accessToken)
    return { status: 'authenticated', accessToken, expiresAt, profile }
  } catch (error) {
    if (error instanceof AuthError && error.status === 401) return { status: 'guest', reason: 'expired' }
    const profile = error instanceof AuthError && error.status === 403 ? 'forbidden' : 'profileFailed'
    return { status: 'authenticated', accessToken, expiresAt, profile }
  }
}

function authenticated({ accessToken, expiresIn }: LoginResponse) {
  return loadAccount(accessToken, Date.now() + expiresIn * 1000)
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const [session, setSession] = useState<AuthState>({ status: 'checking' })
  const channel = useRef<BroadcastChannel | null>(null)

  useEffect(() => {
    if (!('BroadcastChannel' in window)) return
    const events = new BroadcastChannel('wallet-session')
    channel.current = events
    events.onmessage = event => {
      if (event.data === 'logout') setSession({ status: 'guest' })
    }
    return () => {
      events.close()
      channel.current = null
    }
  }, [])

  async function signOut() {
    await logout()
    setSession({ status: 'guest' })
    channel.current?.postMessage('logout')
  }

  const expireSession = useCallback((accessToken: string) => {
    setSession(current => current.status === 'authenticated' && current.accessToken === accessToken
      ? { status: 'guest', reason: 'expired' }
      : current)
  }, [])

  async function signIn(credentials: Credentials) {
    const response = await login(credentials)
    const next = await authenticated(response)
    setSession(current => current === session ? next : current)
  }

  async function retryProfile() {
    if (session.status !== 'authenticated') return
    const next = await loadAccount(session.accessToken, session.expiresAt)
    setSession(current => current === session ? next : current)
  }

  useEffect(() => {
    if (session.status === 'guest') return
    let active = true

    async function renew() {
      try {
        const response = await refreshSession()
        if (!active) return
        const next = await authenticated(response)
        if (active) setSession(current => current === session ? next : current)
      } catch (error) {
        if (!active) return
        const unauthorized = error instanceof AuthError && error.status === 401
        if (!unauthorized) setSession({ status: 'guest', reason: 'sessionUnavailable' })
        else if (session.status === 'authenticated') setSession({ status: 'guest', reason: 'expired' })
        else setSession({ status: 'guest' })
      }
    }

    let timer: number | undefined
    if (session.status === 'checking') {
      void renew()
    } else {
      const remaining = session.expiresAt - Date.now()
      const early = Math.min(30000, remaining / 2)
      timer = window.setTimeout(renew, Math.max(0, remaining - early))
    }
    return () => {
      active = false
      window.clearTimeout(timer)
    }
  }, [session])

  return <AuthContext.Provider value={{ session, signIn, signOut, retryProfile, expireSession }}>{children}</AuthContext.Provider>
}
