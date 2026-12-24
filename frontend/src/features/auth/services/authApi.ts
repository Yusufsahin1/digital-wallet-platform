import type { Credentials, LoginResponse, RegistrationResponse } from '../types/auth'

export class AuthError extends Error {
  constructor(readonly status: number, readonly fields: string[] = []) {
    super(`Authentication request failed (${status})`)
  }
}

async function post(action: 'login' | 'register' | 'refresh', credentials?: Credentials) {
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
  return response.json()
}

export async function register(credentials: Credentials): Promise<RegistrationResponse> {
  const user = await post('register', credentials)
  if (!user?.id || !user.email) throw new Error('Invalid registration response')
  return user
}

function requestSession(action: 'login' | 'refresh', credentials?: Credentials): Promise<LoginResponse> {
  async function send() {
    const session = await post(action, credentials)
    if (typeof session?.accessToken !== 'string' || !session.accessToken || session.tokenType !== 'Bearer'
      || !Number.isSafeInteger(session.expiresIn) || session.expiresIn <= 0) {
      throw new Error('Invalid session response')
    }
    return session
  }

  // Tabs share the cookie. Wait until the previous response has replaced it.
  return navigator.locks ? navigator.locks.request('wallet-session', send) : send()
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
