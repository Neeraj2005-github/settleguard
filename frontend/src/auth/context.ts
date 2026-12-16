import { createContext, useContext } from 'react'
import type { Account, LoginFields, PasswordFields } from './contracts'
import type { AxiosInstance } from 'axios'

export type SessionNotice = 'expired' | 'password-changed'

interface Auth {
  account: Account | null
  api: AxiosInstance | null
  notice: SessionNotice | null
  login: (fields: LoginFields, signal: AbortSignal) => Promise<void>
  changePassword: (fields: PasswordFields, signal: AbortSignal) => Promise<void>
  logout: () => void
}

export const AuthContext = createContext<Auth | null>(null)

export function useAuth(): Auth {
  const auth = useContext(AuthContext)
  if (!auth) throw new Error('AuthProvider is required')
  return auth
}
