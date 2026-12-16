import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { AxiosError } from 'axios'
import type { AxiosAdapter } from 'axios'
import { MemoryRouter, useNavigate } from 'react-router'
import { describe, expect, it, vi } from 'vitest'
import { AppRoutes } from '../app/AppRoutes'
import { AuthProvider } from '../auth/AuthProvider'
import type { Role } from '../auth/contracts'
import { accountId, response, testToken } from './httpFixtures'

const organizationId = '020f928a-9bc9-4018-8888-762206004001'
const emptyPage = { items: [], page: 0, size: 25, totalElements: 0, totalPages: 0 }

function profile(role: Role) {
  return { id: accountId, organizationId, role, username: role === 'ADMIN' ? 'demo_admin' : 'demo_operator' }
}

function fixture(role: Role = 'OPERATOR', options: { expiry?: number; passwordStatus?: 401 | 403 | 409 } = {}) {
  return vi.fn<AxiosAdapter>((config) => {
    if (config.url === '/auth/login') {
      return response(config, 200, { accessToken: testToken(options.expiry), tokenType: 'Bearer', expiresIn: 900 })
    }
    if (config.url === '/auth/me') return response(config, 200, profile(role))
    if (config.url === '/auth/password') {
      if (options.passwordStatus === 401) return response(config, 401, { code: 'UNAUTHENTICATED' })
      if (options.passwordStatus === 403) return response(config, 403, { code: 'FORBIDDEN' })
      if (options.passwordStatus === 409) return response(config, 409, { code: 'CURRENT_PASSWORD_INVALID' })
      return response(config, 204)
    }
    return response(config, 200, emptyPage)
  })
}

function DirectNavigation() {
  const navigate = useNavigate()
  return <>
    <button onClick={() => navigate('/users')}>Test open users</button>
    <button onClick={() => navigate('/reports')}>Test open reports</button>
  </>
}

function openApp(adapter: AxiosAdapter = fixture(), path = '/login') {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const user = userEvent.setup()
  render(<QueryClientProvider client={queryClient}>
    <MemoryRouter initialEntries={[path]}>
      <AuthProvider adapter={adapter}><AppRoutes /><DirectNavigation /></AuthProvider>
    </MemoryRouter>
  </QueryClientProvider>)
  return { user, queryClient }
}

const samplePassword = 'synthetic-initial-password'
const nextPassword = 'synthetic-updated-password'

async function signIn(user: ReturnType<typeof userEvent.setup>, username = 'Demo_Operator') {
  await user.type(screen.getByLabelText('Username'), username)
  await user.type(screen.getByLabelText('Password', { exact: true }), samplePassword)
  await user.click(screen.getByRole('button', { name: 'Sign in' }))
}

async function changePassword(user: ReturnType<typeof userEvent.setup>, confirmation = nextPassword) {
  await user.type(screen.getByLabelText('Current password', { exact: true }), samplePassword)
  await user.type(screen.getByLabelText('New password', { exact: true }), nextPassword)
  await user.type(screen.getByLabelText('Confirm new password', { exact: true }), confirmation)
  await user.click(screen.getByRole('button', { name: 'Change password' }))
}

describe('Authentication and routing', () => {
  it('renders labeled login controls and toggles password visibility by keyboard', async () => {
    const { user } = openApp()
    const password = screen.getByLabelText('Password', { exact: true })
    expect(screen.getByRole('heading', { name: 'Sign in to SettleGuard' })).toBeVisible()
    expect(screen.getByLabelText('Username')).toBeRequired()
    expect(password).toHaveAttribute('type', 'password')
    screen.getByRole('button', { name: 'Show password' }).focus()
    await user.keyboard('{Enter}')
    expect(password).toHaveAttribute('type', 'text')
    await user.keyboard('{Enter}')
    expect(password).toHaveAttribute('type', 'password')
  })

  it('validates required fields and focuses the first invalid control', async () => {
    const adapter = fixture()
    const { user } = openApp(adapter)
    await user.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByText('Enter your username.')).toBeVisible()
    expect(screen.getByText('Enter your password.')).toBeVisible()
    expect(screen.getByLabelText('Username')).toHaveFocus()
    expect(adapter).not.toHaveBeenCalled()
  })

  it('signs in as OPERATOR and exposes only operator and account navigation', async () => {
    const { user } = openApp()
    await signIn(user)
    expect(await screen.findByRole('heading', { name: 'Overview' })).toBeVisible()
    const nav = within(screen.getByRole('navigation', { name: 'Workspace' }))
    expect(nav.getByRole('link', { name: 'Overview' })).toHaveAttribute('aria-current', 'page')
    expect(nav.getByRole('link', { name: 'Reports' })).toBeVisible()
    expect(nav.getByRole('link', { name: 'Account settings' })).toBeVisible()
    expect(nav.queryByRole('link', { name: 'User management' })).not.toBeInTheDocument()
    expect(screen.getByText('demo_operator')).toBeVisible()
    expect(screen.getByText('OPERATOR')).toBeVisible()
    expect(localStorage.length).toBe(0)
    expect(sessionStorage.length).toBe(0)
  })

  it('waits for the server role check before rendering protected routes', async () => {
    let finish!: () => void
    const login = fixture()
    const adapter: AxiosAdapter = (config) => config.url === '/auth/me'
      ? new Promise((resolve) => { finish = () => { void response(config, 200, profile('OPERATOR')).then(resolve) } })
      : login(config)
    const { user } = openApp(adapter, '/reports')
    await signIn(user)
    expect(await screen.findByRole('button', { name: 'Signing in…' })).toBeDisabled()
    expect(screen.queryByRole('heading', { name: 'Reports' })).not.toBeInTheDocument()
    await act(async () => finish())
    expect(await screen.findByRole('heading', { name: 'Reports' })).toBeVisible()
    expect(await screen.findByText(/to download its report/)).toBeVisible()
  })

  it('protects initial navigation without a token', async () => {
    const adapter = fixture()
    openApp(adapter, '/investigations')
    expect(await screen.findByRole('heading', { name: 'Sign in to SettleGuard' })).toBeVisible()
    expect(screen.queryByRole('heading', { name: 'Investigations' })).not.toBeInTheDocument()
    expect(adapter).not.toHaveBeenCalled()
  })

  it('keeps an operator out of the ADMIN route entered directly', async () => {
    const { user } = openApp()
    await signIn(user)
    await screen.findByRole('heading', { name: 'Overview' })
    await user.click(screen.getByRole('button', { name: 'Test open users' }))
    expect(await screen.findByRole('heading', { name: 'Access denied' })).toBeVisible()
    expect(screen.queryByRole('heading', { name: 'User management' })).not.toBeInTheDocument()
  })

  it('uses the ADMIN profile and guards direct financial routes', async () => {
    const { user } = openApp(fixture('ADMIN'))
    await signIn(user, 'Demo_Admin')
    expect(await screen.findByRole('heading', { name: 'User management' })).toBeVisible()
    expect(screen.getByText('demo_admin')).toBeVisible()
    expect(screen.getByText('ADMIN')).toBeVisible()
    const nav = within(screen.getByRole('navigation', { name: 'Workspace' }))
    expect(nav.getAllByRole('link').map((link) => link.textContent?.trim())).toEqual(['User management', 'Account settings'])
    await user.click(screen.getByRole('button', { name: 'Test open reports' }))
    expect(await screen.findByRole('heading', { name: 'Access denied' })).toBeVisible()
    expect(screen.queryByRole('heading', { name: 'Reports' })).not.toBeInTheDocument()
  })

  it('shows a not-found view for an unknown address', () => {
    openApp(fixture(), '/missing')
    expect(screen.getByRole('heading', { name: 'Page not found' })).toBeVisible()
    expect(screen.getByRole('link', { name: 'Go to sign in' })).toHaveAttribute('href', '/login')
  })

  it('uses a generic message for invalid credentials', async () => {
    const { user } = openApp((config) => response(config, 401, { code: 'INVALID_CREDENTIALS', detail: 'private detail' }))
    await signIn(user)
    expect(await screen.findByRole('alert')).toHaveTextContent('The username or password is incorrect.')
    expect(screen.queryByText('private detail')).not.toBeInTheDocument()
  })

  it('shows a network error without pretending that a session exists', async () => {
    const { user } = openApp((config) => Promise.reject(new AxiosError('Network failure', 'ERR_NETWORK', config)))
    await signIn(user)
    expect(await screen.findByRole('alert')).toHaveTextContent('Could not reach SettleGuard.')
    expect(screen.queryByRole('navigation', { name: 'Workspace' })).not.toBeInTheDocument()
  })

  it('provides Retry-After guidance for rate-limited login', async () => {
    const { user } = openApp((config) => response(config, 429, { code: 'LOGIN_THROTTLED' }, { 'retry-after': '60' }))
    await signIn(user)
    expect(await screen.findByRole('alert')).toHaveTextContent('Try again in 60 seconds.')
  })

  it('does not treat a CORS denial as an operator role', async () => {
    const login = fixture()
    const { user } = openApp((config) => config.url === '/auth/login'
      ? login(config) : response(config, 403, { code: 'ORIGIN_FORBIDDEN' }))
    await signIn(user)
    expect(await screen.findByRole('alert')).toHaveTextContent('Sign-in could not be completed.')
    expect(screen.queryByText('OPERATOR')).not.toBeInTheDocument()
  })

  it('rejects an issued token that has already expired', async () => {
    const { user } = openApp(fixture('OPERATOR', { expiry: Math.floor(Date.now() / 1000) - 1 }))
    await signIn(user)
    expect(await screen.findByRole('alert')).toBeVisible()
    expect(screen.queryByRole('heading', { name: 'Overview' })).not.toBeInTheDocument()
  })

  it('clears an expired open session when the tab becomes visible', async () => {
    const { user, queryClient } = openApp()
    await signIn(user)
    await screen.findByRole('heading', { name: 'Overview' })
    queryClient.setQueryData(['scoped'], 'test account data')
    const clock = vi.spyOn(Date, 'now').mockReturnValue(Date.now() + 901_000)
    try {
      act(() => { document.dispatchEvent(new Event('visibilitychange')) })
      expect(await screen.findByRole('status')).toHaveTextContent('Your session ended.')
      expect(queryClient.getQueryData(['scoped'])).toBeUndefined()
    } finally {
      clock.mockRestore()
    }
  })

  it('clears authentication and private query results on sign out', async () => {
    const { user, queryClient } = openApp()
    queryClient.setQueryData(['prior-account'], 'old session data')
    await signIn(user)
    await screen.findByRole('heading', { name: 'Overview' })
    expect(queryClient.getQueryData(['prior-account'])).toBeUndefined()
    queryClient.setQueryData(['scoped'], 'test account data')
    await user.click(screen.getByRole('button', { name: 'Sign out' }))
    expect(await screen.findByRole('heading', { name: 'Sign in to SettleGuard' })).toBeVisible()
    expect(queryClient.getQueryData(['scoped'])).toBeUndefined()
    expect(screen.queryByText('demo_operator')).not.toBeInTheDocument()
  })
})

describe('Account password changes', () => {
  async function openSettings(adapter = fixture()) {
    const view = openApp(adapter)
    await signIn(view.user)
    const nav = await screen.findByRole('navigation', { name: 'Workspace' })
    await view.user.click(within(nav).getByRole('link', { name: 'Account settings' }))
    await screen.findByRole('heading', { name: 'Change password' })
    return view
  }

  it('validates password confirmation before sending the request', async () => {
    const adapter = fixture()
    const { user } = await openSettings(adapter)
    await changePassword(user, 'mistyped-confirmation')
    expect(await screen.findByText('The new passwords do not match.')).toBeVisible()
    expect(adapter.mock.calls.some(([config]) => config.url === '/auth/password')).toBe(false)
  })

  it('sends only backend request fields and requires new login after HTTP 204', async () => {
    const adapter = fixture()
    const { user, queryClient } = await openSettings(adapter)
    queryClient.setQueryData(['scoped'], 'sensitive fixture')
    await changePassword(user)
    const request = adapter.mock.calls.find(([config]) => config.url === '/auth/password')?.[0]
    expect(JSON.parse(request?.data)).toEqual({ currentPassword: samplePassword, newPassword: nextPassword })
    expect(request?.headers.get('Authorization')).toMatch(/^Bearer /)
    expect(await screen.findByRole('status')).toHaveTextContent('Password changed. Sign in with your new password.')
    expect(queryClient.getQueryData(['scoped'])).toBeUndefined()
  })

  it('clears the session after a protected HTTP 401', async () => {
    const { user } = await openSettings(fixture('OPERATOR', { passwordStatus: 401 }))
    await changePassword(user)
    expect(await screen.findByRole('status')).toHaveTextContent('Your session ended.')
    expect(screen.queryByRole('heading', { name: 'Account settings' })).not.toBeInTheDocument()
  })

  it('blocks password submission before sending the payload when the session has expired', async () => {
    const adapter = fixture()
    const { user } = await openSettings(adapter)
    const clock = vi.spyOn(Date, 'now').mockReturnValue(Date.now() + 901_000)
    try {
      await changePassword(user)
      expect(await screen.findByRole('status')).toHaveTextContent('Your session ended.')
      expect(adapter.mock.calls.some(([config]) => config.url === '/auth/password')).toBe(false)
    } finally {
      clock.mockRestore()
    }
  })

  it('keeps the session and surfaces a protected HTTP 403', async () => {
    const { user } = await openSettings(fixture('OPERATOR', { passwordStatus: 403 }))
    await changePassword(user)
    expect(await screen.findByRole('alert')).toHaveTextContent('Your account cannot perform this action.')
    expect(screen.getByRole('heading', { name: 'Account settings' })).toBeVisible()
  })

  it('shows current password errors on the corresponding field', async () => {
    const { user } = await openSettings(fixture('OPERATOR', { passwordStatus: 409 }))
    await changePassword(user)
    expect(await screen.findByText('The current password is incorrect.')).toBeVisible()
    expect(screen.getByLabelText('Current password', { exact: true })).toHaveFocus()
  })
})
