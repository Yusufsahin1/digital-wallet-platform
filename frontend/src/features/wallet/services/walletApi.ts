export interface Wallet {
  walletNumber: string
  walletType: 'CUSTOMER' | 'MERCHANT'
  balance: number
  currency: 'TRY'
  status: 'ACTIVE' | 'FROZEN' | 'CLOSED'
  createdAt: string
}

export class WalletError extends Error {
  constructor(readonly status: number, readonly detail?: string) {
    super(`Wallet request failed (${status})`)
  }
}

const wallets = '/api/v1/wallets'

export type CashAction = 'deposit' | 'withdraw'
export type CashRequest = { action: CashAction; amount: number; key: string }

export async function postCash(token: string, { action, amount, key }: CashRequest) {
  const path = action === 'deposit' ? 'deposits' : 'withdrawals'
  const response = await fetch(`${wallets}/me/${path}`, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${token}`,
      'Content-Type': 'application/json',
      'Idempotency-Key': key,
    },
    body: JSON.stringify({ amount }),
    signal: AbortSignal.timeout(15000),
  })
  if (!response.ok) {
    const problem = await response.json().catch(() => null)
    throw new WalletError(response.status, problem?.detail)
  }
  const receipt = await response.json()
  const expectedType = action === 'deposit' ? 'DEPOSIT' : 'WITHDRAWAL'
  if (!receipt?.transactionId || receipt.transactionType !== expectedType
    || receipt.amount !== amount || receipt.currency !== 'TRY' || !Number.isFinite(receipt.balanceAfter)) {
    throw new Error('Invalid transaction receipt')
  }
}

async function request(token: string, signal: AbortSignal, method: 'GET' | 'POST') {
  return fetch(method === 'GET' ? wallets + '/me' : wallets, {
    method, headers: { Authorization: `Bearer ${token}` },
    cache: 'no-store', signal: AbortSignal.any([signal, AbortSignal.timeout(15000)]),
  })
}

async function readWallet(response: Response): Promise<Wallet> {
  if (!response.ok) throw new WalletError(response.status)
  const wallet = await response.json()
  if (typeof wallet?.walletNumber !== 'string' || !/^[0-9]{12}$/.test(wallet.walletNumber)
    || !['CUSTOMER', 'MERCHANT'].includes(wallet.walletType)
    || !Number.isFinite(wallet.balance) || wallet.balance < 0 || wallet.currency !== 'TRY'
    || !['ACTIVE', 'FROZEN', 'CLOSED'].includes(wallet.status)
    || typeof wallet.createdAt !== 'string' || !Number.isFinite(Date.parse(wallet.createdAt))) {
    throw new Error('Invalid wallet response')
  }
  return wallet
}

export async function getWallet(token: string, signal: AbortSignal) {
  const response = await request(token, signal, 'GET')
  if (response.status === 404) return null
  return readWallet(response)
}

export async function openWallet(token: string, signal: AbortSignal) {
  const response = await request(token, signal, 'POST')
  // Another tab may have opened this account's wallet first.
  if (response.status === 409) return getWallet(token, signal)
  return readWallet(response)
}
