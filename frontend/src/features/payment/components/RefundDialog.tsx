import { useEffect, useRef, useState } from 'react'
import type { Language } from '../../auth/copy'
import { useAuth } from '../../auth/hooks/useAuth'
import { walletCopy } from '../../wallet/copy'
import { paymentCopy } from '../copy'
import { PaymentError, postRefund, type PaymentResponse } from '../services/paymentApi'

type Props = {
  payment: PaymentResponse
  walletNumber: string
  language: Language
  onClose: (refresh: boolean) => void
}

export function RefundDialog({ payment, walletNumber, language, onClose }: Props) {
  const { session, expireSession } = useAuth()
  const text = { ...walletCopy[language], ...paymentCopy[language] }
  const storageKey = 'refund:' + walletNumber + ':' + payment.id
  const dialog = useRef<HTMLDialogElement>(null)
  const sending = useRef(false)
  const [busy, setBusy] = useState(false)
  const [retries, setRetries] = useState(0)
  const [message, setMessage] = useState<keyof typeof text>(() => {
    try {
      return sessionStorage.getItem(storageKey) ? 'refundUnknown' : 'refundNotice'
    } catch {
      return 'storage'
    }
  })
  const review = message === 'refundNotice'
  const retry = message === 'refundUnknown'
  const success = message === 'REFUNDED'
  const pending = message === 'refundWaiting'
  const title = review || retry ? text.refund : success ? text.REFUNDED : pending ? text.REFUND_PENDING : text.refundFailed

  useEffect(() => {
    const element = dialog.current!
    element.showModal()
    return () => element.close()
  }, [])

  async function confirm() {
    if (sending.current || session.status !== 'authenticated') return
    let key: string
    try {
      const saved = sessionStorage.getItem(storageKey)
      if (retry && !saved) return setMessage('storage')
      key = saved ?? crypto.randomUUID()
      sessionStorage.setItem(storageKey, key)
    } catch {
      return setMessage('storage')
    }
    sending.current = true
    setBusy(true)
    try {
      const refund = await postRefund(session.accessToken, payment, key)
      clearKey()
      if (refund.status === 'COMPLETED') setMessage('REFUNDED')
      else if (refund.status === 'PENDING') setMessage('refundWaiting')
      else if (refund.failureReason === 'INSUFFICIENT_FUNDS') setMessage('insufficient')
      else if (refund.failureReason === 'BALANCE_LIMIT_EXCEEDED') setMessage('refundLimit')
      else setMessage('refundUnavailable')
    } catch (error) {
      const status = error instanceof PaymentError ? error.status : undefined
      if (status === 401) expireSession(session.accessToken)
      else if (status === 400 || status === 403 || status === 404 || status === 409) {
        clearKey()
        setMessage(status === 403 ? 'refundDenied' : status === 400 ? 'rejected' : 'refundConflict')
      } else {
        if (retry) setRetries(count => count + 1)
        setMessage('refundUnknown')
      }
    } finally {
      sending.current = false
      setBusy(false)
    }
  }

  function clearKey() {
    try {
      sessionStorage.removeItem(storageKey)
    } catch {
      // A storage failure must not hide the server's definitive response.
    }
  }

  function close() {
    if (!sending.current) onClose(!review && message !== 'storage')
  }

  return (
    <dialog className="cash-dialog" ref={dialog} aria-labelledby="refund-title"
      onCancel={event => { event.preventDefault(); close() }}>
      <h2 id="refund-title" aria-live="polite">{title}</h2>
      <dl className="border-y border-[var(--line)] py-4">
        <div>
          <dt>{text.reference}</dt>
          <dd className="mt-1 mb-4 font-mono text-sm wrap-anywhere">{payment.id}</dd>
        </div>
        <div className="flex justify-between gap-2">
          <dt>{text.amount}</dt>
          <dd className="font-semibold">
            {new Intl.NumberFormat(language === 'tr' ? 'tr-TR' : 'en-US', { style: 'currency', currency: 'TRY' }).format(payment.amount)}
          </dd>
        </div>
      </dl>
      {!success && <p role={review || pending ? 'status' : 'alert'} className="mt-4 text-sm">{text[message]}</p>}
      {retry && retries > 0 && <p role="status" className="mt-2 text-sm">{text.unconfirmedRetries} {retries}</p>}
      <div className="cash-actions">
        <button className="cash-secondary" disabled={busy} onClick={close}>{review ? text.cancel : text.close}</button>
        {(review || retry) && (
          <button className="primary" disabled={busy} onClick={confirm}>
            {busy ? text.processing : retry ? text.refundRetry : text.confirmRefund}
          </button>
        )}
      </div>
    </dialog>
  )
}
