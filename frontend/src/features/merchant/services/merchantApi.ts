export type ApplicationRequest = { businessName: string; businessDescription: string }

export type ApplicationResponse = ApplicationRequest & {
  id: string
  createdAt: string
} & (
  | { status: 'PENDING' }
  | { status: 'REJECTED'; rejectionReason: string }
  | { status: 'APPROVED'; merchantCode: string }
)

export class MerchantError extends Error {
  constructor(readonly status: number) {
    super(`Merchant application request failed (${status})`)
  }
}

const applications = '/api/v1/merchant-applications'

async function readApplication(response: Response): Promise<ApplicationResponse> {
  if (!response.ok) throw new MerchantError(response.status)
  const data = await response.json()
  if (!data?.id || typeof data.businessName !== 'string' || typeof data.businessDescription !== 'string'
    || !Number.isFinite(Date.parse(data.createdAt)) || !['PENDING', 'REJECTED', 'APPROVED'].includes(data.status)
    || (data.status === 'REJECTED' && typeof data.rejectionReason !== 'string')
    || (data.status === 'APPROVED' && !/^MRC-[0-9]{8}$/.test(data.merchantCode))) {
    throw new Error('Invalid merchant application response')
  }
  return data
}

export async function getApplication(token: string, signal: AbortSignal) {
  const response = await fetch(`${applications}/me`, {
    headers: { Authorization: `Bearer ${token}` }, cache: 'no-store',
    signal: AbortSignal.any([signal, AbortSignal.timeout(15000)]),
  })
  return response.status === 404 ? null : readApplication(response)
}

export async function submitApplication(token: string, request: ApplicationRequest, signal: AbortSignal) {
  const response = await fetch(applications, {
    method: 'POST', headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
    body: JSON.stringify(request), signal: AbortSignal.any([signal, AbortSignal.timeout(15000)]),
  })
  // An application submitted in another tab may already be pending or approved.
  if (response.status === 409) return getApplication(token, signal)
  return readApplication(response)
}
