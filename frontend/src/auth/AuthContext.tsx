import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react'
import { authApi } from '../api/endpoints'
import { refreshSession, setAccessToken, setSessionHandlers } from '../api/client'
import type { AuthResponse, User } from '../api/types'

interface AuthState {
  user: User | null
  /** True until we have tried to restore a session from the refresh cookie. */
  loading: boolean
  isAdmin: boolean
  login: (email: string, password: string) => Promise<void>
  register: (email: string, password: string, displayName: string) => Promise<void>
  logout: () => Promise<void>
}

const AuthContext = createContext<AuthState | null>(null)

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<User | null>(null)
  const [loading, setLoading] = useState(true)

  useEffect(() => {
    setSessionHandlers({ onLost: () => setUser(null) })
    let cancelled = false
    ;(async () => {
      // A returning visitor still has the refresh cookie; trade it for a fresh access token.
      if (await refreshSession()) {
        try {
          const me = await authApi.me()
          if (!cancelled) setUser(me)
        } catch {
          if (!cancelled) setUser(null)
        }
      }
      if (!cancelled) setLoading(false)
    })()
    return () => {
      cancelled = true
    }
  }, [])

  const accept = useCallback((res: AuthResponse) => {
    setAccessToken(res.accessToken)
    setUser(res.user)
  }, [])

  const value = useMemo<AuthState>(
    () => ({
      user,
      loading,
      isAdmin: user?.role === 'ADMIN',
      login: async (email, password) => accept(await authApi.login(email, password)),
      register: async (email, password, name) => accept(await authApi.register(email, password, name)),
      logout: async () => {
        try {
          await authApi.logout()
        } finally {
          setAccessToken(null)
          setUser(null)
        }
      },
    }),
    [user, loading, accept],
  )

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

// eslint-disable-next-line react-refresh/only-export-components
export function useAuth(): AuthState {
  const ctx = useContext(AuthContext)
  if (!ctx) throw new Error('useAuth must be used inside AuthProvider')
  return ctx
}
