import { useEffect, useState } from 'react'
import type { Language } from '../../auth/copy'
import { useAuth } from '../../auth/hooks/useAuth'
import { walletCopy } from '../../wallet/copy'
import type { Wallet } from '../../wallet/services/walletApi'
import { paymentCopy } from '../copy'
import { getPayments, PaymentError, type PaymentHistoryResponse, type PaymentResponse } from '../services/paymentApi'
import { RefundDialog } from './RefundDialog'

type Props = { wallet: Wallet; language: Language; onRefresh: () => void }

export function PaymentHistory({ wallet, language, onRefresh }: Props) {
  const { session, expireSession } = useAuth()
  const token = session.status === 'authenticated' ? session.accessToken : undefined
  const merchant = wallet.walletType === 'MERCHANT'
  const text = paymentCopy[language]
  const locale = language === 'tr' ? 'tr-TR' : 'en-US'
  const date = new Intl.DateTimeFormat(locale, { dateStyle: 'medium', timeStyle: 'short' })
  const money = new Intl.NumberFormat(locale, { style: 'currency', currency: 'TRY' })
  const [page, setPage] = useState(0)
  const [attempt, setAttempt] = useState(0)
  const [result, setResult] = useState<PaymentHistoryResponse | 'failed'>()
  const [selected, setSelected] = useState<PaymentResponse>()

  useEffect(() => {
    if (!token) return
    const controller = new AbortController()
    setResult(undefined)
    getPayments(token, page, controller.signal).then(data => {
      if (!controller.signal.aborted) setResult(data)
    }).catch(error => {
      if (controller.signal.aborted) return
      if (error instanceof PaymentError && error.status === 401) expireSession(token)
      else setResult('failed')
    })
    return () => controller.abort()
  }, [token, page, attempt, expireSession])

  return (
    <>
      <section className="wallet-history" aria-labelledby="payments-title">
        <h2 className="sr-only" id="payments-title">{merchant ? text.received : text.sent}</h2>
        {!result ? <p className="mt-4" role="status">{walletCopy[language].historyLoading}</p>
          : result === 'failed' ? (
            <div role="alert" className="mt-4">
              {text.loadFailed}
              <button onClick={() => setAttempt(value => value + 1)}>{walletCopy[language].retry}</button>
            </div>
          ) : (
            <>
              {!result.items.length && <p className="intro">{text.empty}</p>}
              <ul>
                {result.items.map(payment => (
                  <li className="payment-row" key={payment.id}>
                    <div>
                      <p>{merchant ? '#' + payment.id.slice(0, 8) : payment.merchantCode}</p>
                      <time dateTime={payment.createdAt}>{date.format(new Date(payment.createdAt))}</time>
                      <small>{text[payment.status]}{!merchant && ' · #' + payment.id.slice(0, 8)}</small>
                    </div>
                    <div className="text-right">
                      <span>{money.format(payment.amount)}</span>
                      {merchant && payment.status === 'COMPLETED' && (
                        <button onClick={() => setSelected(payment)}>{text.refund}</button>
                      )}
                    </div>
                  </li>
                ))}
              </ul>
              <div className="flex">
                {page > 0 && <button onClick={() => setPage(page - 1)}>{text.previous}</button>}
                {result.hasNext && <button onClick={() => setPage(page + 1)}>{text.next}</button>}
              </div>
            </>
          )}
      </section>
      {selected && (
        <RefundDialog payment={selected} walletNumber={wallet.walletNumber} language={language}
          onClose={refresh => {
            setSelected(undefined)
            if (refresh) onRefresh()
          }} />
      )}
    </>
  )
}
