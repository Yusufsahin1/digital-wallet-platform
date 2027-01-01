export type PaymentRequest = { merchantCode: string; amount: number }
export type PendingPayment = PaymentRequest & { key: string; id?: string }
export type PaymentResponse = PaymentRequest & {
  id: string
  currency: 'TRY'
  status: 'PENDING' | 'COMPLETED' | 'FAILED' | 'REFUND_PENDING' | 'REFUNDED'
  failureReason?: string
}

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
    || !['PENDING', 'COMPLETED', 'FAILED', 'REFUND_PENDING', 'REFUNDED'].includes(payment.status)
    || (payment.status === 'PENDING') !== (response.status === 202)) {
    throw new Error('Invalid payment response')
  }
  return payment
}
