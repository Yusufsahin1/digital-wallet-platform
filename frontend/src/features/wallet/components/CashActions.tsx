import { useRef, useState, type SubmitEvent } from 'react'
import { Icon } from '../../../components/Icon'
import type { Language } from '../../auth/copy'
import { useAuth } from '../../auth/hooks/useAuth'
import { walletCopy } from '../copy'
import { postCash, WalletError, type CashAction, type CashRequest, type Wallet } from '../services/walletApi'

type Props = { wallet: Wallet; language: Language; onComplete: (action: CashAction) => void }
type ErrorKey = 'invalid' | 'insufficient' | 'cap' | 'inactive' | 'rejected' | 'storage' | 'denied'
  | 'recipientInvalid' | 'self' | 'unavailable'

function parseAmount(input: string, action: CashAction) {
  const value = input.trim()
  if (!/^[0-9]+([.,][0-9]{1,2})?$/.test(value)) return null
  const amount = Number(value.replace(',', '.'))
  if (action === 'transfer') return amount >= 0.01 && amount <= 25000 ? amount : null
  return amount >= 1 && amount <= 50000 ? amount : null
}

function restoreRequest(storageKey: string): CashRequest | null {
  try {
    const saved = JSON.parse(sessionStorage.getItem(storageKey) ?? 'null')
    const transfer = saved?.action === 'transfer' && typeof saved.recipientWalletNumber === 'string'
      && /^[0-9]{12}$/.test(saved.recipientWalletNumber)
    if ((transfer || saved?.action === 'deposit' || saved?.action === 'withdraw')
      && typeof saved.amount === 'number' && parseAmount(String(saved.amount), saved.action) === saved.amount
      && typeof saved.key === 'string' && /^[0-9a-f-]{36}$/i.test(saved.key)) return saved
  } catch {
    // Storage access is checked again before sending a new request.
  }
  return null
}

function rejection(error: WalletError): ErrorKey {
  if (error.detail === 'These wallets cannot complete this transfer.') return 'unavailable'
  if (error.status === 403) return 'denied'
  if (error.detail === 'Insufficient wallet balance.') return 'insufficient'
  if (error.detail === 'The operation would exceed the wallet balance limit.') return 'cap'
  if (error.detail === 'The wallet is not active.') return 'inactive'
  return 'rejected'
}

export function CashActions({ wallet, language, onComplete }: Props) {
  const { session, expireSession } = useAuth()
  const text = walletCopy[language]
  const storageKey = 'cash:' + wallet.walletNumber
  const dialog = useRef<HTMLDialogElement>(null)
  const sending = useRef(false)
  const [pending, setPending] = useState(() => restoreRequest(storageKey))
  const [action, setAction] = useState<CashAction>('deposit')
  const [input, setInput] = useState('')
  const [recipient, setRecipient] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<ErrorKey>()
  const isTransfer = action === 'transfer'
  const titles = { deposit: text.depositTitle, withdraw: text.withdrawTitle, transfer: text.transferTitle }

  function show(next: CashAction) {
    setAction(next)
    setRecipient(pending?.action === 'transfer' ? pending.recipientWalletNumber : '')
    setInput(pending ? pending.amount.toFixed(2).replace('.', language === 'tr' ? ',' : '.') : '')
    setError(undefined)
    dialog.current?.showModal()
  }

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    if (sending.current || session.status !== 'authenticated') return
    const recipientWalletNumber = recipient.replaceAll(' ', '')
    if (isTransfer && !/^[0-9]{12}$/.test(recipientWalletNumber)) return setError('recipientInvalid')
    if (isTransfer && recipientWalletNumber === wallet.walletNumber) return setError('self')
    const amount = parseAmount(input, action)
    if (amount === null) return setError('invalid')

    // A timeout can occur after commit. Save the exact request before sending.
    const request: CashRequest = pending ?? (isTransfer
      ? { action, amount, key: crypto.randomUUID(), recipientWalletNumber }
      : { action, amount, key: crypto.randomUUID() })
    try {
      sessionStorage.setItem(storageKey, JSON.stringify(request))
    } catch {
      return setError('storage')
    }
    sending.current = true
    setBusy(true)
    setError(undefined)
    try {
      await postCash(session.accessToken, request)
      sessionStorage.removeItem(storageKey)
      setPending(null)
      dialog.current?.close()
      onComplete(request.action)
    } catch (failure) {
      if (failure instanceof WalletError && failure.status === 401) {
        setPending(request)
        expireSession(session.accessToken)
      } else if (failure instanceof WalletError && [400, 403, 404, 409].includes(failure.status)) {
        sessionStorage.removeItem(storageKey)
        setPending(null)
        setError(rejection(failure))
      } else {
        setPending(request)
      }
    } finally {
      sending.current = false
      setBusy(false)
    }
  }

  return (
    <>
      {pending ? (
        <div className="cash-actions">
          <button className="primary" onClick={() => show(pending.action)}>{text.resume}</button>
        </div>
      ) : wallet.status === 'ACTIVE' ? (
        <div className="quick-actions">
          <button type="button" onClick={() => show('deposit')}>
            <Icon name="deposit" size={24} />{text.deposit}
          </button>
          <button type="button" onClick={() => show('withdraw')}>
            <Icon name="withdraw" size={24} />{text.withdraw}
          </button>
          {wallet.walletType === 'CUSTOMER' && (
            <button type="button" onClick={() => show('transfer')}>
              <Icon name="transfer" size={24} />{text.transfer}
            </button>
          )}
        </div>
      ) : <p className="hint">{text.inactive}</p>}
      <dialog ref={dialog} className="cash-dialog" aria-labelledby="cash-title"
        onCancel={event => { if (sending.current) event.preventDefault() }}>
        <form onSubmit={submit} noValidate>
          <h2 id="cash-title">{titles[action]}</h2>
          {isTransfer && (
            <div className="mb-5">
              <label htmlFor="recipient">{text.recipient}</label>
              <input id="recipient" autoFocus inputMode="numeric" autoComplete="off" placeholder="0000 0000 0000"
                value={recipient} readOnly={busy || !!pending}
                aria-invalid={error === 'recipientInvalid' || error === 'self' || error === 'unavailable'}
                onChange={event => {
                  setRecipient(event.target.value)
                  setError(undefined)
                }} />
            </div>
          )}
          <label htmlFor="cash-amount">{text.amount}</label>
          <div className="relative">
            <input id="cash-amount" inputMode="decimal" autoComplete="off" autoFocus={!isTransfer}
              placeholder={language === 'tr' ? '0,00' : '0.00'} value={input}
              readOnly={busy || !!pending} aria-invalid={error === 'invalid'}
              aria-describedby="cash-help" onChange={event => {
                setInput(event.target.value)
                setError(undefined)
              }} />
            <span className="absolute right-4 top-3.5 font-semibold">TRY</span>
          </div>
          <p className="hint" id="cash-help" aria-live="polite">
            {pending ? text.unknown : isTransfer ? text.transferLimits : text.limits}
          </p>
          {error && <p role="alert" className="error">{text[error]}</p>}
          <div className="cash-actions">
            <button type="button" className="cash-secondary" disabled={busy} onClick={() => dialog.current?.close()}>
              {pending ? text.close : text.cancel}
            </button>
            <button className="primary" type="submit" disabled={busy}>
              {busy ? text.processing : pending ? text.resend : text[action]}
            </button>
          </div>
        </form>
      </dialog>
    </>
  )
}
