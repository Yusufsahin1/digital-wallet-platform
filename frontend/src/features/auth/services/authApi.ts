import type { AccountType, Credentials, LoginResponse, RegistrationResponse, UserProfile } from '../types/auth'

export class AuthError extends Error {
  constructor(readonly status: number, readonly fields: string[] = []) {
    super(`Authentication request failed (${status})`)
  }
}

async function post(action: 'login' | `register/${AccountType}` | 'refresh' | 'logout', credentials?: Credentials) {
  const response = await fetch(`/api/v1/auth/${action}`, {
    method: 'POST',
    credentials: 'same-origin',
    headers: credentials ? { 'Content-Type': 'application/json' } : { 'X-Requested-With': 'XMLHttpRequest' },
    body: credentials && JSON.stringify({ email: credentials.email, password: credentials.password }),
    signal: AbortSignal.timeout(15000),
  })

  if (!response.ok) {
    const problem = await response.json().catch(() => null)
    throw new AuthError(response.status, Array.isArray(problem?.fields) ? problem.fields : [])
  }
  if (action === 'logout') {
    if (response.status !== 204) throw new AuthError(response.status)
    return
  }
  return response.json()
}

export async function register(type: AccountType, credentials: Credentials): Promise<RegistrationResponse> {
  const user = await post(`register/${type}`, credentials)
  if (!user?.id || !user.email || user.role !== type.toUpperCase()) throw new Error('Invalid registration response')
  return user
}

// Tabs share the cookie. Wait until the previous response has replaced it.
function withSessionLock<T>(send: () => Promise<T>): Promise<T> {
  return navigator.locks ? navigator.locks.request('wallet-session', send) : send()
}

function requestSession(action: 'login' | 'refresh', credentials?: Credentials): Promise<LoginResponse> {
  return withSessionLock(async () => {
    const session = await post(action, credentials)
    if (typeof session?.accessToken !== 'string' || !session.accessToken || session.tokenType !== 'Bearer'
      || !Number.isSafeInteger(session.expiresIn) || session.expiresIn <= 0) {
      throw new Error('Invalid session response')
    }
    return session
  })
}

export async function logout(): Promise<void> {
  await withSessionLock(() => post('logout'))
}

export async function getProfile(accessToken: string): Promise<UserProfile> {
  const response = await fetch('/api/v1/users/me', {
    headers: { Authorization: `Bearer ${accessToken}` },
    signal: AbortSignal.timeout(15000),
    cache: 'no-store',
  })
  if (!response.ok) throw new AuthError(response.status)
  const user = await response.json()
  if (typeof user?.id !== 'string' || !user.id || typeof user.email !== 'string' || !user.email
    || !['CUSTOMER', 'MERCHANT', 'ADMIN'].includes(user.role)
    || !['ACTIVE', 'SUSPENDED'].includes(user.status)) throw new Error('Invalid profile response')
  return user
}

export function login(credentials: Credentials) {
  return requestSession('login', credentials)
}

let pendingRefresh: Promise<LoginResponse> | undefined

export function refreshSession() {
  // StrictMode can run the initial effect twice before the first request finishes.
  pendingRefresh ??= requestSession('refresh').finally(() => {
    pendingRefresh = undefined
  })
  return pendingRefresh
}
