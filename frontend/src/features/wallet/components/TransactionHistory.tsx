import { useEffect, useState } from 'react'
import { Icon } from '../../../components/Icon'
import type { Language } from '../../auth/copy'
import { useAuth } from '../../auth/hooks/useAuth'
import { walletCopy } from '../copy'
import { getHistory, WalletError, type Transaction } from '../services/walletApi'

export function TransactionHistory({ language }: { language: Language }) {
  const text = walletCopy[language]
  const locale = language === 'tr' ? 'tr-TR' : 'en-US'
  const date = new Intl.DateTimeFormat(locale, { dateStyle: 'medium', timeStyle: 'short' })
  const money = new Intl.NumberFormat(locale, { style: 'currency', currency: 'TRY', signDisplay: 'always' })
  const { session, expireSession } = useAuth()
  const token = session.status === 'authenticated' ? session.accessToken : undefined
  const [items, setItems] = useState<Transaction[]>([])
  const [page, setPage] = useState(0)
  const [attempt, setAttempt] = useState(0)
  const [state, setState] = useState<'loading' | 'more' | 'end' | 'failed'>('loading')

  useEffect(() => {
    if (!token) return
    const controller = new AbortController()
    setState('loading')
    getHistory(token, page, controller.signal).then(result => {
      if (controller.signal.aborted) return
      setItems(previous => {
        // A new transaction can push the last item onto the next page.
        const seen = new Set(previous.map(item => item.transactionId))
        return [...previous, ...result.items.filter(item => !seen.has(item.transactionId))]
      })
      setState(result.hasNext ? 'more' : 'end')
    }).catch(error => {
      if (controller.signal.aborted) return
      if (error instanceof WalletError && error.status === 401) expireSession(token)
      else setState('failed')
    })
    return () => controller.abort()
  }, [token, page, attempt, expireSession])

  return (
    <section className="wallet-history" aria-labelledby="history-title">
      <h2 className="sr-only" id="history-title">{text.history}</h2>
      <ul>
        {items.map(item => {
          const incoming = item.amount > 0
          const icon = item.transactionType === 'DEPOSIT' ? 'deposit'
            : item.transactionType === 'WITHDRAWAL' ? 'withdraw'
            : incoming ? 'received' : 'transfer'
          const label = item.transactionType === 'TRANSFER'
            ? (incoming ? text.received : text.sent) : text[item.transactionType]
          return (
            <li key={item.transactionId} className={incoming ? 'incoming' : undefined}>
              <Icon name={icon} size={18} />
              <div>
                <p>{label}</p>
                <time dateTime={item.createdAt}>{date.format(new Date(item.createdAt))}</time>
              </div>
              <span>{money.format(item.amount)}</span>
            </li>
          )
        })}
      </ul>
      {state === 'end' && !items.length && <p className="intro">{text.historyEmpty}</p>}
      {state === 'loading' && <p className="mt-4" role="status">{text.historyLoading}</p>}
      {state === 'failed' && (
        <div role="alert" className="mt-4">
          <p>{text.historyFailed}</p>
          <button onClick={() => setAttempt(value => value + 1)}>{text.retry}</button>
        </div>
      )}
      {state === 'more' && (
        <button onClick={() => setPage(value => value + 1)}>{text.more}<Icon name="down" size={15} /></button>
      )}
    </section>
  )
}
