import type { Credentials, LoginResponse, RegistrationResponse } from '../types/auth'

export class AuthError extends Error {
  constructor(readonly status: number, readonly fields: string[] = []) {
    super(`Authentication request failed (${status})`)
  }
}

async function post(action: 'login' | 'register', { email, password }: Credentials) {
  const response = await fetch(`/api/v1/auth/${action}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ email, password }),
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

export async function login(credentials: Credentials): Promise<LoginResponse> {
  const session = await post('login', credentials)
  if (!session?.accessToken || session.tokenType !== 'Bearer') throw new Error('Invalid login response')
  return session
}
