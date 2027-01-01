import { useRef, useState, type SubmitEvent } from 'react'
import { Icon } from '../../../components/Icon'
import type { Language } from '../../auth/copy'
import { useAuth } from '../../auth/hooks/useAuth'
import { walletCopy } from '../../wallet/copy'
import type { Wallet } from '../../wallet/services/walletApi'
import { paymentCopy } from '../copy'
import { PaymentError, postPayment, type PaymentResponse, type PendingPayment } from '../services/paymentApi'

type Props = { wallet: Wallet; language: Language; onComplete: () => void }
type Step = { type: 'edit' }
  | { type: 'review' | 'pending'; request: PendingPayment }
  | { type: 'result'; payment: PaymentResponse }

const codePattern = /^MRC-[0-9]{8}$/

function parseAmount(value: string) {
  if (!/^\d+([.,]\d{1,2})?$/.test(value.trim())) return null
  const amount = Number(value.replace(',', '.'))
  return amount >= 0.01 && amount <= 50000 ? amount : null
}

function restore(storageKey: string): Step {
  try {
    const request = JSON.parse(sessionStorage.getItem(storageKey) ?? 'null')
    if (typeof request?.key === 'string' && /^[0-9a-f-]{36}$/i.test(request.key)
      && typeof request.merchantCode === 'string' && codePattern.test(request.merchantCode)
      && typeof request.amount === 'number' && parseAmount(String(request.amount)) === request.amount) {
      return { type: 'pending', request }
    }
  } catch {
    // Verify storage again before submitting anything.
  }
  return { type: 'edit' }
}

export function PaymentForm({ wallet, language, onComplete }: Props) {
  const { session, expireSession } = useAuth()
  const text = { ...walletCopy[language], ...paymentCopy[language] }
  const storageKey = 'payment:' + wallet.walletNumber
  const dialog = useRef<HTMLDialogElement>(null)
  const sending = useRef(false)
  const [step, setStep] = useState<Step>(() => restore(storageKey))
  const [code, setCode] = useState('')
  const [input, setInput] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<keyof typeof text>()
  const pending = step.type === 'pending'
  const result = step.type === 'result' ? step.payment : undefined
  const details = 'request' in step ? step.request : result
  if (wallet.status !== 'ACTIVE' && !pending && !busy && !result) return null

  function review(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    const merchantCode = code.trim().toUpperCase()
    if (!codePattern.test(merchantCode)) return setError('invalidCode')
    const amount = parseAmount(input)
    if (amount === null) return setError('limits')
    setError(undefined)
    setStep({ type: 'review', request: { merchantCode, amount, key: crypto.randomUUID() } })
  }

  async function send() {
    if (sending.current || session.status !== 'authenticated' || !('request' in step)) return
    const { request } = step
    try {
      sessionStorage.setItem(storageKey, JSON.stringify(request))
    } catch {
      return setError('storage')
    }
    sending.current = true
    setBusy(true)
    setError(undefined)
    try {
      const payment = await postPayment(session.accessToken, request)
      if (payment.status === 'PENDING') {
        const saved = { ...request, id: payment.id }
        sessionStorage.setItem(storageKey, JSON.stringify(saved))
        setStep({ type: 'pending', request: saved })
      } else {
        sessionStorage.removeItem(storageKey)
        setStep({ type: 'result', payment })
      }
    } catch (failure) {
      const status = failure instanceof PaymentError ? failure.status : undefined
      if (status === 401) expireSession(session.accessToken)
      if (!request.id && (status === 400 || status === 404 || status === 409 || (!pending && status === 403))) {
        sessionStorage.removeItem(storageKey)
        setCode(request.merchantCode)
        setInput(String(request.amount))
        setStep({ type: 'edit' })
        setError(status === 404 ? 'notFound' : status === 409 ? 'conflict' : status === 403 ? 'denied' : 'invalid')
      } else {
        setStep({ type: 'pending', request })
        if (pending) setError(status === 403 ? 'denied' : 'checkFailed')
      }
    } finally {
      sending.current = false
      setBusy(false)
    }
  }

  function close() {
    if (pending) return
    setStep({ type: 'edit' })
    setCode('')
    setInput('')
    setError(undefined)
    if (result && result.status !== 'FAILED') onComplete()
  }

  return (
    <>
      <button type="button" aria-label={pending ? text.PENDING : text.pay} onClick={() => dialog.current?.showModal()}>
        <Icon name={pending ? 'refresh' : 'pay'} size={24} />{pending ? text.resume : text.pay}
      </button>
      <dialog ref={dialog} className="cash-dialog" aria-labelledby="payment-title" onClose={close}
        onCancel={event => { if (sending.current) event.preventDefault() }}>
        <h2 id="payment-title" aria-live="polite">
          {result ? text[result.status] : pending ? text.PENDING : details ? text.review : text.title}
        </h2>
        {!details ? (
          <form onSubmit={review} noValidate onInput={() => setError(undefined)}>
            <label htmlFor="merchant-code">{text.code}</label>
            <input id="merchant-code" autoFocus autoComplete="off" placeholder="MRC-12345678"
              value={code} onChange={event => setCode(event.target.value)}
              aria-invalid={error === 'invalidCode' || error === 'notFound'} />
            <label htmlFor="payment-amount" className="mt-5">{text.amount}</label>
            <div className="relative">
              <input id="payment-amount" inputMode="decimal" autoComplete="off" value={input}
                placeholder={language === 'tr' ? '0,00' : '0.00'} onChange={event => setInput(event.target.value)}
                aria-invalid={error === 'limits'} aria-describedby="payment-limits" />
              <span className="absolute right-4 top-3.5 font-semibold">TRY</span>
            </div>
            <p id="payment-limits" className={error === 'limits' ? 'error' : 'hint'}>{text.limits}</p>
            {error && error !== 'limits' && <p role="alert" className="error">{text[error]}</p>}
            <div className="cash-actions">
              <button type="button" className="cash-secondary" onClick={() => dialog.current?.close()}>{text.cancel}</button>
              <button className="primary">{text.review}</button>
            </div>
          </form>
        ) : (
          <>
            <dl className="grid grid-cols-[auto_1fr] gap-y-3 border-y border-[var(--line)] py-4">
              <dt>{text.code}</dt><dd className="text-right font-semibold">{details.merchantCode}</dd>
              <dt>{text.amount}</dt>
              <dd className="text-right font-semibold">
                {new Intl.NumberFormat(language === 'tr' ? 'tr-TR' : 'en-US', { style: 'currency', currency: 'TRY' }).format(details.amount)}
              </dd>
            </dl>
            {step.type === 'review' && <p className="mt-4 text-sm">{text.checkDetails}</p>}
            {pending && <p className="mt-4 text-sm" role="status">{details.id ? text.waiting : text.unknown}</p>}
            {result?.status === 'FAILED' && (
              <p role="alert" className="error">{result.failureReason === 'INSUFFICIENT_FUNDS' ? text.insufficient : text.unavailable}</p>
            )}
            {error && <p role="alert" className="error">{text[error]}</p>}
            <div className="cash-actions">
              {step.type === 'review' ? (
                <button className="cash-secondary" disabled={busy} onClick={() => { setError(undefined); setStep({ type: 'edit' }) }}>
                  {text.edit}
                </button>
              ) : (
                <button className="cash-secondary" disabled={busy} onClick={() => dialog.current?.close()}>{text.close}</button>
              )}
              {!result && (
                <button className="primary" disabled={busy} onClick={send}>
                  {busy ? text.processing : pending ? details.id ? text.check : text.retry : text.confirm}
                </button>
              )}
            </div>
          </>
        )}
      </dialog>
    </>
  )
}
