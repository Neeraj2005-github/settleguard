import type { ReactNode } from 'react'
import { Navigate, Outlet, Route, Routes, useLocation } from 'react-router'
import { useAuth } from '../auth/context'
import type { Role } from '../auth/contracts'
import { AppShell } from '../layouts/AppShell'
import { AccountPage } from '../pages/AccountPage'
import { LoginPage } from '../pages/LoginPage'
import { OverviewPage, PendingPage, RouteMessage } from '../pages/WorkspacePages'
import { landingPath, workspacePages } from './workspace'

function RequireAccount() {
  const { account } = useAuth()
  const location = useLocation()
  return account ? <Outlet /> : <Navigate to="/login" replace state={{ from: location.pathname }} />
}

function RequireRole({ role, children }: { role: Role; children: ReactNode }) {
  const { account } = useAuth()
  return account?.role === role ? children : <Navigate to="/forbidden" replace />
}

function SignInRoute() {
  const { account } = useAuth()
  const { state } = useLocation()
  if (!account) return <LoginPage />

  const requested = workspacePages.find(({ path }) => path === state?.from)
  const canReturn = requested && (!requested.role || requested.role === account.role)
  return <Navigate to={canReturn ? requested.path : landingPath(account.role)} replace />
}

function IndexRoute() {
  const { account } = useAuth()
  return <Navigate to={account ? landingPath(account.role) : '/login'} replace />
}

function NotFoundRoute() {
  const { account } = useAuth()
  return account ? <AppShell /> : <main className="public-error"><RouteMessage /></main>
}

export function AppRoutes() {
  return (
    <Routes>
      <Route index element={<IndexRoute />} />
      <Route path="/login" element={<SignInRoute />} />
      <Route element={<RequireAccount />}>
        <Route element={<AppShell />}>
          <Route path="/account" element={<AccountPage />} />
          <Route path="/forbidden" element={<RouteMessage forbidden />} />
          {workspacePages.map(({ path, title, description, role, icon }) => role && (
            <Route key={path} path={path} element={<RequireRole role={role}>
              {path === '/overview' ? <OverviewPage /> : <PendingPage title={title} description={description} icon={icon} />}
            </RequireRole>} />
          ))}
        </Route>
      </Route>
      <Route element={<NotFoundRoute />}><Route path="*" element={<RouteMessage />} /></Route>
    </Routes>
  )
}
