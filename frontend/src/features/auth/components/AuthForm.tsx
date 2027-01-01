import { useEffect, useState, type SubmitEvent } from 'react'
import { Link } from 'react-router'
import { Icon } from '../../../components/Icon'
import type { Labels } from '../copy'
import { AuthError, register } from '../services/authApi'
import { useAuth } from '../hooks/useAuth'
import type { AccountType } from '../types/auth'

type AuthFormProps = {
  mode: 'login' | 'register'
  text: Labels
}

type FieldErrors = Partial<Record<'email' | 'password' | 'confirm', keyof Labels>>

export function AuthForm({ mode, text }: AuthFormProps) {
  const registering = mode === 'register'
  const [accountType, setAccountType] = useState<AccountType>('customer')
  const { session, signIn } = useAuth()
  const [visible, setVisible] = useState(false)
  const [errors, setErrors] = useState<FieldErrors>({})
  const [pending, setPending] = useState(false)
  const [message, setMessage] = useState<keyof Labels | undefined>(
    !registering && session.status === 'guest' ? session.reason : undefined
  )
  const title = text[mode]

  useEffect(() => {
    document.title = title
  }, [title])

  async function handleSubmit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    if (pending) return
    setMessage(undefined)
    const form = event.currentTarget
    const data = new FormData(form)
    const email = String(data.get('email')).trim()
    const password = String(data.get('password'))
    const next: FieldErrors = {}

    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email) || email.length > 254) next.email = 'invalidEmail'
    if (!password.trim()) next.password = 'required'
    else if (registering && Array.from(password).length < 15) next.password = 'rule'
    else if (new TextEncoder().encode(password).length > 72) next.password = 'tooLong'
    if (registering && password !== data.get('confirm')) next.confirm = 'mismatch'

    setErrors(next)
    const first = Object.keys(next)[0]
    if (first) {
      form.querySelector<HTMLInputElement>('#' + first)?.focus()
      return
    }

    setPending(true)
    try {
      if (!registering) {
        await signIn({ email, password })
        return
      }
      await register(accountType, { email, password })
      form.reset()
      setVisible(false)
      setMessage('registered')
    } catch (error) {
      if (error instanceof AuthError && error.status === 400) {
        const fields: FieldErrors = {}
        if (error.fields.includes('email')) fields.email = 'invalidEmail'
        if (error.fields.includes('password')) fields.password = 'invalidPassword'
        setErrors(fields)
        if (!fields.email && !fields.password) setMessage('invalidRequest')
      } else if (error instanceof AuthError && error.status === 409) {
        setErrors({ email: 'duplicateEmail' })
      } else if (error instanceof AuthError && error.status === 401) {
        setMessage('invalidCredentials')
      } else {
        setMessage('unavailable')
      }
    } finally {
      setPending(false)
    }
  }

  return (
    <div className="w-full max-w-[400px]">
      <h1>{title}</h1>
      <p className="intro">{text[registering ? 'registerIntro' : 'loginIntro']}</p>
      <form method="post" noValidate onSubmit={handleSubmit} className="grid gap-4 md:gap-5"
        onInput={event => {
          setMessage(undefined)
          if (event.target instanceof HTMLInputElement && event.target.type !== 'radio') {
            const name = event.target.name
            setErrors(previous => ({
              ...previous,
              [name]: undefined,
              ...(name === 'password' && { confirm: undefined }),
            }))
          }
        }}>
        {registering && (
          <fieldset disabled={pending}>
            <legend className="sr-only">{text.accountType}</legend>
            <div className="account-types">
              {(['customer', 'merchant'] as const).map(type => (
                <label key={type}>
                  <input type="radio" name="accountType" value={type} checked={accountType === type}
                    onChange={() => setAccountType(type)} />
                  <Icon name={type === 'customer' ? 'profile' : 'business'} />
                  {text[type]}
                </label>
              ))}
            </div>
          </fieldset>
        )}
        <div>
          <label htmlFor="email">{text.email}</label>
          <input id="email" name="email" type="email" autoComplete="email" required readOnly={pending}
            placeholder={text.emailHint} aria-invalid={!!errors.email}
            aria-describedby={errors.email ? 'email-error' : undefined} />
          {errors.email && <p id="email-error" className="error">{text[errors.email]}</p>}
        </div>
        <div>
          <label htmlFor="password">{text.password}</label>
          <div className="relative">
            <input id="password" name="password" type={visible ? 'text' : 'password'} required readOnly={pending}
              autoComplete={registering ? 'new-password' : 'current-password'}
              placeholder={registering ? text.newPassword : text.passwordHint} aria-invalid={!!errors.password}
              aria-describedby={errors.password || registering ? 'password-help' : undefined} />
            <button type="button" className="icon-button reveal" aria-label={visible ? text.hide : text.show}
              onClick={() => setVisible(!visible)}>
              <Icon name={visible ? 'hidden' : 'eye'} size={20} />
            </button>
          </div>
          {(errors.password || registering) && (
            <p id="password-help" className={errors.password ? 'error' : 'hint'}>
              {errors.password ? text[errors.password] : text.rule}
            </p>
          )}
        </div>
        {registering && (
          <div>
            <label htmlFor="confirm">{text.confirm}</label>
            <input id="confirm" name="confirm" type={visible ? 'text' : 'password'} autoComplete="new-password"
              required readOnly={pending} placeholder={text.repeat} aria-invalid={!!errors.confirm}
              aria-describedby={errors.confirm ? 'confirm-error' : undefined} />
            {errors.confirm && <p id="confirm-error" className="error">{text[errors.confirm]}</p>}
          </div>
        )}
        <button type="submit" disabled={pending} className="primary mt-2 flex items-center justify-center gap-3 disabled:opacity-70">
          {pending ? text.pending : registering ? text.signUp : text.signIn} <Icon name="arrow" size={19} />
        </button>
        {message && <p role="status" className={message === 'registered' ? 'text-sm' : 'error'}>
          {text[message]}
        </p>}
      </form>
      <p className="switch-page mt-7 text-center text-[15px]">
        {registering ? text.existing : text.newHere}{' '}
        <Link to={registering ? '/login' : '/register'}>{registering ? text.signIn : text.createLink}</Link>
      </p>
    </div>
  )
}
