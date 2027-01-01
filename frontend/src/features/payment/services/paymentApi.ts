export type PaymentRequest = { merchantCode: string; amount: number }
export type PendingPayment = PaymentRequest & { key: string; id?: string }
export type PaymentResponse = PaymentRequest & {
  id: string
  createdAt: string
  currency: 'TRY'
  status: 'PENDING' | 'COMPLETED' | 'FAILED' | 'REFUND_PENDING' | 'REFUNDED'
  failureReason?: string
}

export type PaymentHistoryResponse = { items: PaymentResponse[]; page: number; size: number; hasNext: boolean }
type RefundResponse = {
  id: string; paymentId: string; amount: number; currency: 'TRY'
  status: 'PENDING' | 'COMPLETED' | 'FAILED'; failureReason?: string
}

const uuid = /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i
const statuses = ['PENDING', 'COMPLETED', 'FAILED', 'REFUND_PENDING', 'REFUNDED']

export class PaymentError extends Error {
  constructor(readonly status: number) {
    super(`Payment request failed (${status})`)
  }
}

export async function postPayment(token: string, request: PendingPayment): Promise<PaymentResponse> {
  const { key, merchantCode, amount } = request
  const response = await fetch('/api/v1/payments', {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}`, 'Idempotency-Key': key, 'Content-Type': 'application/json' },
    body: JSON.stringify({ merchantCode, amount }),
    signal: AbortSignal.timeout(15000),
  })
  if (!response.ok) throw new PaymentError(response.status)
  const payment = await response.json()
  if (typeof payment?.id !== 'string' || !payment.id || (request.id && payment.id !== request.id)
    || payment.merchantCode !== merchantCode || payment.amount !== amount || payment.currency !== 'TRY'
    || !statuses.includes(payment.status)
    || (payment.status === 'PENDING') !== (response.status === 202)) {
    throw new Error('Invalid payment response')
  }
  return payment
}

export async function getPayments(token: string, page: number, signal: AbortSignal): Promise<PaymentHistoryResponse> {
  const response = await fetch(`/api/v1/payments?page=${page}&size=10`, {
    headers: { Authorization: `Bearer ${token}` },
    cache: 'no-store',
    signal: AbortSignal.any([signal, AbortSignal.timeout(15000)]),
  })
  if (!response.ok) throw new PaymentError(response.status)
  const data: PaymentHistoryResponse = await response.json()
  if (data?.page !== page || data.size !== 10 || typeof data.hasNext !== 'boolean'
    || !Array.isArray(data.items) || !data.items.every(item => uuid.test(item?.id)
      && /^MRC-[0-9]{8}$/.test(item.merchantCode) && statuses.includes(item.status)
      && Number.isFinite(item.amount) && item.amount > 0 && item.currency === 'TRY'
      && Number.isFinite(Date.parse(item.createdAt)))) {
    throw new Error('Invalid payment history')
  }
  return data
}

export async function postRefund(token: string, payment: PaymentResponse, key: string): Promise<RefundResponse> {
  const response = await fetch(`/api/v1/payments/${payment.id}/refunds`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}`, 'Idempotency-Key': key },
    signal: AbortSignal.timeout(15000),
  })
  if (!response.ok) throw new PaymentError(response.status)
  const refund = await response.json()
  if (!uuid.test(refund?.id) || refund.paymentId !== payment.id || refund.amount !== payment.amount
    || refund.currency !== 'TRY' || !['PENDING', 'COMPLETED', 'FAILED'].includes(refund.status)
    || (refund.status === 'PENDING') !== (response.status === 202)) {
    throw new Error('Invalid refund response')
  }
  return refund
}
