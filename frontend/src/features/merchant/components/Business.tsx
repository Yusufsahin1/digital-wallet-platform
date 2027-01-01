import { Link } from 'react-router'
import { Icon } from '../../../components/Icon'
import { copy, type Language } from '../../auth/copy'
import { walletCopy } from '../../wallet/copy'

export function Business({ email, language }: { email: string, language: Language }) {
  const text = copy[language]
  return (
    <div className="w-full max-w-[480px]">
      <h1>{text.businessAccount}</h1>
      <p className="mt-4 break-all font-medium">{email}</p>
      <p className="intro">{text.businessIntro}</p>
      <Link to="/dashboard" className="inline-flex items-center gap-2">
        {walletCopy[language].title}<Icon name="arrow" />
      </Link>
    </div>
  )
}
