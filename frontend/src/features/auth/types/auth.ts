export type Credentials = {
  email: string
  password: string
}

export type UserProfile = {
  id: string
  email: string
  role: 'CUSTOMER' | 'MERCHANT' | 'ADMIN'
  status: 'ACTIVE' | 'SUSPENDED'
}

export type RegistrationResponse = UserProfile
export type AccountType = 'customer' | 'merchant'

export type LoginResponse = {
  accessToken: string
  tokenType: 'Bearer'
  expiresIn: number
}
