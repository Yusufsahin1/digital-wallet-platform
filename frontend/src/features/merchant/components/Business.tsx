import { useCallback, useEffect, useRef, useState, type SubmitEvent } from 'react'
import { Link } from 'react-router'
import { Icon } from '../../../components/Icon'
import type { Language } from '../../auth/copy'
import { useAuth } from '../../auth/hooks/useAuth'
import { walletCopy } from '../../wallet/copy'
import { merchantCopy } from '../copy'
import {
  getApplication, MerchantError, submitApplication, type ApplicationRequest, type ApplicationResponse,
} from '../services/merchantApi'

type State = 'loading' | 'ready' | 'sending' | 'invalid' | 'failed' | 'denied' | 'uncertain'

export function Business({ email, language }: { email: string, language: Language }) {
  const text = merchantCopy[language]
  const { session, expireSession } = useAuth()
  const token = session.status === 'authenticated' ? session.accessToken : undefined
  const [application, setApplication] = useState<ApplicationResponse | null>(null)
  const [state, setState] = useState<State>('loading')
  const [draft, setDraft] = useState<ApplicationRequest>()
  const [feedback, setFeedback] = useState<'copied' | 'copyFailed'>()
  const current = useRef<AbortController | null>(null)

  const load = useCallback(async (request?: ApplicationRequest) => {
    if (!token) return
    current.current?.abort()
    const controller = new AbortController()
    current.current = controller
    setState(request ? 'sending' : 'loading')
    try {
      const result = request
        ? await submitApplication(token, request, controller.signal)
        : await getApplication(token, controller.signal)
      if (controller.signal.aborted) return
      setApplication(result)
      if (result && result.status !== 'REJECTED') setDraft(undefined)
      setState('ready')
    } catch (error) {
      if (controller.signal.aborted) return
      const status = error instanceof MerchantError ? error.status : undefined
      if (status === 401) expireSession(token)
      else if (status === 403) setState('denied')
      else if (request && status === 400) setState('invalid')
      else setState(request ? 'uncertain' : 'failed')
    }
  }, [token, expireSession])

  useEffect(() => {
    void load()
    return () => current.current?.abort()
  }, [load])

  useEffect(() => {
    if (!feedback) return
    const timer = window.setTimeout(() => setFeedback(undefined), 3000)
    return () => window.clearTimeout(timer)
  }, [feedback])

  const businessName = draft?.businessName ?? application?.businessName ?? ''
  const businessDescription = draft?.businessDescription ?? application?.businessDescription ?? ''

  function handleSubmit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    if (state === 'sending') return
    if (!businessName.trim() || !businessDescription.trim()) {
      setState('invalid')
      return
    }
    void load({ businessName: businessName.trim(), businessDescription: businessDescription.trim() })
  }

  async function copyCode(code: string) {
    try {
      await navigator.clipboard.writeText(code)
      setFeedback('copied')
    } catch {
      setFeedback('copyFailed')
    }
  }

  const refresh = (
    <button className="refresh-wallet" onClick={() => load()}>
      <Icon name="refresh" size={17} />{text.refresh}
    </button>
  )

  return (
    <div className="w-full max-w-[560px]">
      <h1>{text.title}</h1>
      <p className="mt-2 wrap-anywhere text-[var(--secondary)]">{email}</p>
      <div aria-live="polite" className="mt-7 grid gap-4">
        {state === 'loading' ? <p role="status">{text.loading}</p>
          : state === 'denied' || state === 'failed' || state === 'uncertain' ? (
            <div role="alert">
              <p className="error">{text[state]}</p>
              {state !== 'denied' && refresh}
            </div>
          ) : (
            <>
              {application ? (
                <div className="flex flex-wrap items-center justify-between gap-2 border-y border-[var(--line)] py-3">
                  <strong className={application.status === 'REJECTED' ? 'text-[var(--error)]' : 'text-[var(--accent)]'}>
                    {text[application.status]}
                  </strong>
                  <span className="text-sm text-[var(--secondary)]">
                    {text.submitted} · {new Date(application.createdAt).toLocaleDateString(language === 'tr' ? 'tr-TR' : 'en-US')}
                  </span>
                </div>
              ) : (
                <div>
                  <h2 className="text-xl font-semibold">{text.apply}</h2>
                  <p className="mt-2 text-[var(--secondary)]">{text.intro}</p>
                </div>
              )}
              {application?.status === 'REJECTED' && (
                <div className="wrap-anywhere">
                  <h2 className="font-semibold">{text.reason}</h2>
                  <p className="mt-1 whitespace-pre-wrap">{application.rejectionReason}</p>
                </div>
              )}
              {!application || application.status === 'REJECTED' ? (
                <form onSubmit={handleSubmit} noValidate className="grid gap-4"
                  onInput={() => { if (state === 'invalid') setState('ready') }}>
                  <div>
                    <label htmlFor="businessName">{text.name}</label>
                    <input id="businessName" required maxLength={150} value={businessName} readOnly={state === 'sending'}
                      onChange={event => setDraft({ businessName: event.target.value, businessDescription })} />
                  </div>
                  <div>
                    <label htmlFor="businessDescription">{text.description}</label>
                    <textarea id="businessDescription" required maxLength={500} rows={4} placeholder={text.hint}
                      className="block w-full resize-y rounded-[9px] border border-[var(--line)] bg-[var(--field)] px-4 py-3 focus:outline-[var(--accent)]"
                      readOnly={state === 'sending'} value={businessDescription}
                      onChange={event => setDraft({ businessName, businessDescription: event.target.value })} />
                    <p className="hint text-right">{businessDescription.length} / 500</p>
                  </div>
                  {state === 'invalid' && <p role="alert" className="error">{text.invalid}</p>}
                  <button className="primary disabled:opacity-70" disabled={state === 'sending'}>
                    {state === 'sending' ? text.sending : application ? text.resubmit : text.submit}
                  </button>
                </form>
              ) : (
                <div className="grid gap-3 wrap-anywhere">
                  <h2 className="text-2xl font-semibold">{application.businessName}</h2>
                  <p className="whitespace-pre-wrap text-[var(--secondary)]">{application.businessDescription}</p>
                  {application.status === 'PENDING' ? (
                    <div><p>{text.pending}</p>{refresh}</div>
                  ) : (
                    <div className="mt-2 rounded-xl border border-[var(--line)] bg-[var(--field)] p-5">
                      <p className="text-sm text-[var(--secondary)]">{text.code}</p>
                      <div className="my-2 flex flex-wrap items-center justify-between gap-2">
                        <strong className="select-all text-xl tracking-wide">{application.merchantCode}</strong>
                        <button className="refresh-wallet" onClick={() => copyCode(application.merchantCode)}>
                          <Icon name={feedback === 'copied' ? 'check' : 'copy'} />
                          {feedback === 'copied' ? text.copied : text.copy}
                        </button>
                      </div>
                      {feedback === 'copyFailed' && <p role="alert" className="error">{text.copyFailed}</p>}
                      <p className="text-sm text-[var(--secondary)]">{text.share}</p>
                    </div>
                  )}
                </div>
              )}
            </>
          )}
      </div>
      <div className="mt-7 border-t border-[var(--line)] pt-5 text-sm text-[var(--secondary)]">
        {application?.status !== 'APPROVED' && <p className="mb-2">{text.wallet}</p>}
        <Link to="/dashboard" className="inline-flex items-center gap-2">
          {walletCopy[language].title}<Icon name="arrow" />
        </Link>
      </div>
    </div>
  )
}
