export const copy = {
  en: {
    language: 'Language', light: 'Switch to light mode', dark: 'Switch to dark mode',
    login: 'Welcome back', register: 'Create an account',
    loginIntro: 'Sign in to your digital wallet.', registerIntro: 'Enter your details to set up your digital wallet.',
    email: 'Email address', password: 'Password', confirm: 'Confirm password',
    emailHint: 'you@example.com', passwordHint: 'Enter your password',
    newPassword: 'Create a password', repeat: 'Re-enter your password',
    rule: 'Use at least 15 characters.', show: 'Show password', hide: 'Hide password',
    signIn: 'Sign in', signUp: 'Create account',
    newHere: 'Don’t have an account?', existing: 'Already have an account?',
    createLink: 'Create one', simulation: 'Simulated funds only',
    invalidEmail: 'Enter a valid email address.', required: 'Enter your password.',
    tooLong: 'Use at most 72 bytes. Some characters take more than one byte.',
    mismatch: 'The passwords don’t match.',
    preview: 'Preview only. Your details were checked locally and have not been sent.',
  },
  tr: {
    language: 'Dil', light: 'Açık temaya geç', dark: 'Koyu temaya geç',
    login: 'Tekrar hoş geldin', register: 'Hesap oluştur',
    loginIntro: 'Dijital cüzdanına giriş yap.', registerIntro: 'Dijital cüzdanını oluşturmak için bilgilerini gir.',
    email: 'E-posta adresi', password: 'Parola', confirm: 'Parolayı doğrula',
    emailHint: 'ornek@eposta.com', passwordHint: 'Parolanı gir',
    newPassword: 'Parola oluştur', repeat: 'Parolanı tekrar gir',
    rule: 'En az 15 karakter kullan.', show: 'Parolayı göster', hide: 'Parolayı gizle',
    signIn: 'Giriş yap', signUp: 'Hesap oluştur',
    newHere: 'Hesabın yok mu?', existing: 'Zaten hesabın var mı?',
    createLink: 'Hesap oluştur', simulation: 'Yalnızca sanal para kullanılır',
    invalidEmail: 'Geçerli bir e-posta adresi gir.', required: 'Parolanı gir.',
    tooLong: 'En fazla 72 bayt kullan. Bazı karakterler birden fazla bayt tutar.',
    mismatch: 'Parolalar eşleşmiyor.',
    preview: 'Önizleme sürümü. Bilgilerin bu cihazda kontrol edildi ve sunucuya gönderilmedi.',
  },
}

export type Language = keyof typeof copy
export type Labels = typeof copy.en
