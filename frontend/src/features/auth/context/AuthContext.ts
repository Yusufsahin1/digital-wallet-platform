import { createContext } from 'react'
import type { Credentials } from '../types/auth'

export type AuthState =
  | { status: 'checking' }
  | { status: 'guest', reason?: 'expired' | 'sessionUnavailable' }
  | { status: 'authenticated', accessToken: string, expiresAt: number }

export const AuthContext = createContext<{
  session: AuthState
  signIn: (credentials: Credentials) => Promise<void>
  signOut: () => Promise<void>
  expireSession: (accessToken: string) => void
} | null>(null)
