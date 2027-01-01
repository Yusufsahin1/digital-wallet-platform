import { createContext } from 'react'
import type { Credentials, UserProfile } from '../types/auth'

export type AuthState =
  | { status: 'checking' }
  | { status: 'guest', reason?: 'expired' | 'sessionUnavailable' }
  | { status: 'authenticated', accessToken: string, expiresAt: number, profile: UserProfile | 'profileFailed' | 'forbidden' }

export const AuthContext = createContext<{
  session: AuthState
  signIn: (credentials: Credentials) => Promise<void>
  signOut: () => Promise<void>
  retryProfile: () => Promise<void>
  expireSession: (accessToken: string) => void
} | null>(null)
