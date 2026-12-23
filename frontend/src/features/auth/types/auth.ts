export type Credentials = {
  email: string
  password: string
}

export type RegistrationResponse = {
  id: string
  email: string
  role: 'CUSTOMER' | 'MERCHANT' | 'ADMIN'
  status: 'ACTIVE' | 'SUSPENDED'
}

export type LoginResponse = {
  accessToken: string
  tokenType: 'Bearer'
  expiresIn: number
}
