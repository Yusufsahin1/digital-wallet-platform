import { useEffect, useState } from 'react'
import { Icon } from '../../../components/Icon'
import type { Language } from '../../auth/copy'
import { walletCopy } from '../copy'
import type { CashAction, Wallet } from '../services/walletApi'
import { CashActions } from './CashActions'
import { PaymentForm } from '../../payment/components/PaymentForm'

type Props = {
  wallet: Wallet
  language: Language
  hidden: boolean
  toggle: () => void
  onComplete: (action?: CashAction) => void
}

export function WalletOverview({ wallet, language, hidden, toggle, onComplete }: Props) {
  const text = walletCopy[language]
  const locale = language === 'tr' ? 'tr-TR' : 'en-US'
  const [feedback, setFeedback] = useState<'copied' | 'copyFailed'>()
  const amount = new Intl.NumberFormat(locale, { style: 'currency', currency: wallet.currency }).format(wallet.balance)
  const opened = new Intl.DateTimeFormat(locale, { dateStyle: 'long' }).format(new Date(wallet.createdAt))

  useEffect(() => {
    if (!feedback) return
    const timer = window.setTimeout(() => setFeedback(undefined), 3000)
    return () => window.clearTimeout(timer)
  }, [feedback])

  async function copyNumber() {
    try {
      await navigator.clipboard.writeText(wallet.walletNumber)
      setFeedback('copied')
    } catch {
      setFeedback('copyFailed')
    }
  }

  return (
    <div className="wallet-overview">
      <div className="balance-card">
        <svg viewBox="0 0 396 248" preserveAspectRatio="xMaxYMid slice" aria-hidden="true">
          {Array.from({ length: 66 }, (_, i) => (
            <ellipse key={i} cx={420 - i * 1.5} cy="126" rx={72 + i * 1.6} ry="207"
              transform={`rotate(${i * 1.45 - 76} 374 126)`} />
          ))}
        </svg>
        <div>
          <div className="flex items-center gap-2">
            {text.balance}
            <button className="icon-button" aria-label={hidden ? text.show : text.hide} onClick={toggle}>
              <Icon name={hidden ? 'hidden' : 'eye'} />
            </button>
          </div>
          <p className="balance-value">{hidden ? '••••••' : amount}</p>
        </div>
        <div>
          <p>{text.number}</p>
          <div className="flex items-center gap-2">
            <span className="font-mono text-lg tracking-wider">{wallet.walletNumber.match(/.{4}/g)?.join(' ')}</span>
            <button className="icon-button" onClick={copyNumber} aria-label={text.copy}>
              <Icon name={feedback === 'copied' ? 'check' : 'copy'} />
            </button>
            <span className="sr-only" aria-live="polite">{feedback === 'copied' && text.copied}</span>
          </div>
          {feedback === 'copyFailed' && <p role="alert">{text.copyFailed}</p>}
        </div>
      </div>
      <div className="quick-actions">
        <CashActions wallet={wallet} language={language} onComplete={onComplete} />
        {wallet.walletType === 'CUSTOMER' && (
          <PaymentForm wallet={wallet} language={language} onComplete={() => onComplete()} />
        )}
      </div>
      <div className="wallet-details">
        <h2>{text.details}</h2>
        <dl>
          {[
            [text.type, text[wallet.walletType]], [text.status, text[wallet.status]],
            [text.currency, wallet.currency], [text.opened, opened],
          ].map(([label, value]) => (
            <div key={label}>
              <dt>{label}</dt>
              <dd className={label === text.status && wallet.status === 'ACTIVE' ? 'is-active' : undefined}>
                {value}
              </dd>
            </div>
          ))}
        </dl>
      </div>
    </div>
  )
}
