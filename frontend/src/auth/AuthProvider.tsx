import { useQueryClient } from '@tanstack/react-query'
import type { AxiosAdapter } from 'axios'
import { useCallback, useEffect, useRef, useState } from 'react'
import type { ReactNode } from 'react'
import { ApiError, createApiClient } from '../api/client'
import { AuthContext } from './context'
import type { SessionNotice } from './context'
import { adminProfile, loginResponse, tokenHints } from './contracts'
import type { Account, LoginFields, PasswordFields } from './contracts'

interface Session {
  token: string
  expiresAt: number
}

function readTokenHints(token: string) {
  // These values are navigation/expiry hints. A signed, live session is established by Spring Security.
  const payload = token.split('.')[1]
  try {
    const decoded: unknown = JSON.parse(atob((payload ?? '').replace(/-/g, '+').replace(/_/g, '/')))
    return tokenHints.parse(decoded)
  } catch {
    throw new ApiError(undefined, 'INVALID_SESSION_RESPONSE')
  }
}

export function AuthProvider({ children, adapter }: { children: ReactNode; adapter?: AxiosAdapter }) {
  const queryClient = useQueryClient()
  const active = useRef<Session | null>(null)
  const [account, setAccount] = useState<Account | null>(null)
  const [notice, setNotice] = useState<SessionNotice | null>(null)
  const clearQueries = useCallback(() => {
    void queryClient.cancelQueries()
    queryClient.clear()
  }, [queryClient])

  const clearSession = useCallback((reason: SessionNotice | null = null) => {
    active.current = null
    clearQueries()
    setAccount(null)
    setNotice(reason)
  }, [clearQueries])

  const [api] = useState(() => createApiClient({
    adapter,
    token: () => {
      const session = active.current
      if (session && session.expiresAt <= Date.now()) {
        clearSession('expired')
        throw new ApiError(401, 'SESSION_EXPIRED')
      }
      return session?.token
    },
    unauthorized: (token) => {
      if (active.current?.token === token) clearSession('expired')
    },
  }))

  useEffect(() => {
    const session = active.current
    if (!account || !session) return
    const { token, expiresAt } = session

    function checkExpiry() {
      if (active.current?.token === token && expiresAt <= Date.now()) clearSession('expired')
    }

    const timer = window.setTimeout(checkExpiry, Math.max(0, session.expiresAt - Date.now()))
    document.addEventListener('visibilitychange', checkExpiry)
    return () => {
      window.clearTimeout(timer)
      document.removeEventListener('visibilitychange', checkExpiry)
    }
  }, [account, clearSession])

  async function login(fields: LoginFields, signal: AbortSignal) {
    const { data } = await api.post<unknown>('/auth/login', fields, { signal })
    const issued = loginResponse.safeParse(data)
    if (!issued.success) throw new ApiError(undefined, 'INVALID_SESSION_RESPONSE')
    const { accessToken, expiresIn } = issued.data
    const { sub, exp } = readTokenHints(accessToken)
    const expiresAt = Math.min(exp * 1000, Date.now() + expiresIn * 1000)

    let nextAccount: Account
    try {
      const profile = await api.get<unknown>(`/users/${sub}`, {
        signal, headers: { Authorization: `Bearer ${accessToken}` },
      })
      const parsed = adminProfile.safeParse(profile.data)
      if (!parsed.success || parsed.data.id !== sub) throw new ApiError(undefined, 'INVALID_SESSION_RESPONSE')
      nextAccount = parsed.data
    } catch (error) {
      // ADMIN and OPERATOR are the only roles. The protected route returns FORBIDDEN for an active OPERATOR.
      if (!(error instanceof ApiError) || error.status !== 403 || error.code !== 'FORBIDDEN') throw error
      nextAccount = { id: sub, username: fields.username.toLowerCase(), role: 'OPERATOR' }
    }

    signal.throwIfAborted()
    if (expiresAt <= Date.now()) throw new ApiError(401, 'SESSION_EXPIRED')
    clearQueries()
    active.current = { token: accessToken, expiresAt }
    setNotice(null)
    setAccount(nextAccount)
  }

  async function changePassword(fields: PasswordFields, signal: AbortSignal) {
    const session = active.current
    if (!session) throw new ApiError(401, 'UNAUTHENTICATED')
    const { currentPassword, newPassword } = fields
    try {
      await api.post('/auth/password', { currentPassword, newPassword }, { signal })
    } catch (error) {
      if (!(error instanceof ApiError) || error.code !== 'CREDENTIALS_CHANGED') throw error
      if (active.current?.token === session.token) clearSession('expired')
      return
    }
    if (active.current?.token === session.token) clearSession('password-changed')
  }

  return (
    <AuthContext.Provider value={{ account, notice, login, changePassword, logout: clearSession }}>
      {children}
    </AuthContext.Provider>
  )
}
