import { useCallback, useEffect, useRef, useState } from 'react'
import { Icon } from '../../../components/Icon'
import type { Language } from '../../auth/copy'
import { useAuth } from '../../auth/hooks/useAuth'
import { WalletArtwork } from '../../auth/components/WalletArtwork'
import { PaymentHistory } from '../../payment/components/PaymentHistory'
import { paymentCopy } from '../../payment/copy'
import { walletCopy } from '../copy'
import { getWallet, openWallet, WalletError, type CashAction, type Wallet } from '../services/walletApi'
import { WalletOverview } from './WalletOverview'
import { TransactionHistory } from './TransactionHistory'
import '../dashboard.css'

type State = 'loading' | 'empty' | 'opening' | 'denied' | 'failed' | 'uncertain' | Wallet

export function Dashboard({ language }: { language: Language }) {
  const text = walletCopy[language]
  const success = { deposit: text.depositDone, withdraw: text.withdrawDone, transfer: text.transferDone }
  const { session, expireSession } = useAuth()
  const token = session.status === 'authenticated' ? session.accessToken : undefined
  const [state, setState] = useState<State>('loading')
  const [hidden, setHidden] = useState(false)
  const [showPayments, setShowPayments] = useState(false)
  const [completed, setCompleted] = useState<CashAction>()
  const current = useRef<AbortController | null>(null)

  const load = useCallback(async (action: 'read' | 'open') => {
    if (!token) return
    current.current?.abort()
    const controller = new AbortController()
    current.current = controller
    const opening = action === 'open'
    setState(opening ? 'opening' : 'loading')
    try {
      const request = opening ? openWallet : getWallet
      const wallet = await request(token, controller.signal)
      if (!controller.signal.aborted) setState(wallet ?? 'empty')
    } catch (error) {
      if (controller.signal.aborted) return
      if (error instanceof WalletError && error.status === 401) expireSession(token)
      else if (error instanceof WalletError && error.status === 403) setState('denied')
      else setState(opening ? 'uncertain' : 'failed')
    }
  }, [token, expireSession])

  useEffect(() => {
    void load('read')
    return () => current.current?.abort()
  }, [load])

  useEffect(() => {
    if (!completed) return
    const timer = window.setTimeout(() => setCompleted(undefined), 5000)
    return () => window.clearTimeout(timer)
  }, [completed])

  function handleComplete(action?: CashAction) {
    setCompleted(action)
    // A replay returns the original receipt, which can predate other transactions.
    void load('read')
  }

  return (
    <div className="w-full">
      <div className="mb-6 flex items-center justify-between">
        <h1>{text.heading}</h1>
        {typeof state === 'object' && (
          <button className="refresh-wallet" onClick={() => load('read')}>
            <Icon name="refresh" size={17} />{text.refresh}
          </button>
        )}
      </div>
      {typeof state === 'object' ? (
        <WalletOverview wallet={state} language={language} hidden={hidden}
          toggle={() => setHidden(value => !value)} onComplete={handleComplete} />
      ) : state === 'empty' || state === 'opening' ? (
        <div className="open-wallet">
          <WalletArtwork />
          <div className="wallet-invitation">
            <h2>{text.empty}</h2>
            <p>{text.intro}</p>
            <button className="primary flex items-center justify-center gap-3 disabled:opacity-70"
              disabled={state === 'opening'} onClick={() => load('open')}>
              {state === 'opening' ? text.opening : text.open}<Icon name="arrow" />
            </button>
          </div>
        </div>
      ) : state === 'loading' ? <p role="status">{text.loading}</p> : (
        <div role="alert">
          <p>{text[state]}</p>
          {state !== 'denied' && (
            <button className="mt-4 underline" onClick={() => load('read')}>{text.retry}</button>
          )}
        </div>
      )}
      {completed && (
        <p className="cash-success" role="status">
          <Icon name="check" />{success[completed]}
        </p>
      )}
      {typeof state === 'object' && (
        <>
          <div className="history-switch">
            <button aria-pressed={!showPayments} onClick={() => setShowPayments(false)}>{text.history}</button>
            <button aria-pressed={showPayments} onClick={() => setShowPayments(true)}>{paymentCopy[language].payments}</button>
          </div>
          {showPayments
            ? <PaymentHistory wallet={state} language={language} onRefresh={() => load('read')} />
            : <TransactionHistory language={language} />}
        </>
      )}
    </div>
  )
}
