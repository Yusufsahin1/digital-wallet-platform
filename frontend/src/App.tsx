import { useEffect, useState } from 'react'
import { Navigate, NavLink, Route, Routes, useLocation } from 'react-router'
import { Icon } from './components/Icon'
import { AuthForm } from './features/auth/components/AuthForm'
import { copy, type Language } from './features/auth/copy'
import { WalletArtwork } from './features/auth/components/WalletArtwork'
import { ProtectedRoute } from './features/auth/components/ProtectedRoute'
import { Profile } from './features/auth/components/Profile'
import { useAuth } from './features/auth/hooks/useAuth'
import { Business } from './features/merchant/components/Business'
import { Dashboard } from './features/wallet/components/Dashboard'
import { walletCopy } from './features/wallet/copy'

export default function App() {
  const [language, setLanguage] = useState<Language>(() => localStorage.getItem('language') === 'tr' ? 'tr' : 'en')
  const [dark, setDark] = useState(() => document.documentElement.classList.contains('dark'))
  const text = copy[language]
  const { session } = useAuth()
  const signedIn = session.status === 'authenticated'
  const profile = signedIn && typeof session.profile === 'object' ? session.profile : undefined
  const merchant = profile?.role === 'MERCHANT'
  const hasWalletAccess = merchant || profile?.role === 'CUSTOMER'
  const home = hasWalletAccess ? '/dashboard' : '/profile'
  const { pathname } = useLocation()
  const walletTitle = walletCopy[language].title

  useEffect(() => {
    if (!signedIn) return
    document.title = pathname === '/profile' ? text.profile : pathname === '/business' ? text.business : walletTitle
  }, [signedIn, text, pathname, walletTitle])

  useEffect(() => {
    document.documentElement.lang = language
    localStorage.setItem('language', language)
  }, [language])

  useEffect(() => {
    document.documentElement.classList.toggle('dark', dark)
    localStorage.setItem('theme', dark ? 'dark' : 'light')
  }, [dark])

  return (
    <main className={signedIn ? 'account-layout' : 'auth-layout'}>
      {!signedIn && <WalletArtwork />}
      <section className="flex min-w-0 flex-col px-6 sm:px-12">
        <header className="flex items-center justify-end gap-4 py-2 md:py-7">
          {signedIn && (
            <nav className={merchant ? 'account-nav merchant-nav' : 'account-nav'}>
              {hasWalletAccess && <NavLink to="/dashboard"><Icon name="wallet" />{walletTitle}</NavLink>}
              {merchant && <NavLink to="/business"><Icon name="business" />{text.business}</NavLink>}
              <NavLink to="/profile"><Icon name="profile" />{text.profile}</NavLink>
            </nav>
          )}
          <label className="language relative flex items-center gap-2">
            <Icon name="globe" size={17} />
            {language === 'en' ? 'English' : 'Türkçe'}
            <Icon name="down" size={14} />
            <select className="absolute inset-0 w-full cursor-pointer opacity-0"
              aria-label={text.language} value={language}
              onChange={event => setLanguage(event.target.value === 'tr' ? 'tr' : 'en')}>
              <option value="en">English</option>
              <option value="tr">Türkçe</option>
            </select>
          </label>
          <span className="divider" />
          <button type="button" className="icon-button" aria-label={dark ? text.light : text.dark}
            onClick={() => setDark(!dark)}>
            <Icon name={dark ? 'sun' : 'moon'} size={20} />
          </button>
        </header>
        <div className={signedIn ? 'account-content' : 'flex flex-1 items-center justify-center py-4 md:py-8'}>
          {session.status === 'checking' ? <p role="status">{text.checking}</p> : (
            <Routes>
              {!signedIn && (
                <>
                  <Route path="/login" element={<AuthForm key={session.reason ?? 'login'} mode="login" text={text} />} />
                  <Route path="/register" element={<AuthForm key="register" mode="register" text={text} />} />
                </>
              )}
              <Route element={<ProtectedRoute />}>
                {hasWalletAccess && <Route path="/dashboard" element={<Dashboard key={profile.id} language={language} />} />}
                {merchant && <Route path="/business" element={<Business key={profile.id} email={profile.email} language={language} />} />}
                <Route path="/profile" element={<Profile text={text} />} />
              </Route>
              <Route path="*" element={<Navigate to={signedIn ? home : '/login'} replace />} />
            </Routes>
          )}
        </div>
        <footer className="flex items-center justify-center gap-2 py-7 text-[13px]">
          <Icon name="info" size={15} />{text.simulation}
        </footer>
      </section>
    </main>
  )
}
