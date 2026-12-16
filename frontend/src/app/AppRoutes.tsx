import type { ReactNode } from 'react'
import { Navigate, Outlet, Route, Routes, useLocation } from 'react-router'
import { useAuth } from '../auth/context'
import type { Role } from '../auth/contracts'
import { AppShell } from '../layouts/AppShell'
import { AccountPage } from '../pages/AccountPage'
import { LoginPage } from '../pages/LoginPage'
import { OverviewPage, RouteMessage } from '../pages/WorkspacePages'
import { ImportDetailPage, ImportsPage } from '../pages/ImportsPage'
import { ReconciliationCreatePage, ReconciliationPage, RunDetailPage } from '../pages/ReconciliationPages'
import { InvestigationDetailPage, InvestigationsPage } from '../pages/InvestigationsPages'
import { ReportsPage } from '../pages/ReportsPage'
import { UserDetailPage, UsersPage } from '../pages/UsersPage'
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

  const from: unknown = state?.from
  const requested = typeof from === 'string' && workspacePages.find(({ path }) =>
    from === path || (['/imports', '/reconciliation', '/investigations', '/users'].includes(path)
      && new RegExp(`^${path}/[a-zA-Z0-9-]+$`).test(from)))
  const canReturn = requested && (!requested.role || requested.role === account.role)
  return <Navigate to={typeof from === 'string' && canReturn ? from : landingPath(account.role)} replace />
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
          <Route element={<RequireRole role="OPERATOR"><Outlet /></RequireRole>}>
            <Route path="/overview" element={<OverviewPage />} />
            <Route path="/imports" element={<ImportsPage />} />
            <Route path="/imports/:id" element={<ImportDetailPage />} />
            <Route path="/reconciliation" element={<ReconciliationPage />} />
            <Route path="/reconciliation/new" element={<ReconciliationCreatePage />} />
            <Route path="/reconciliation/:id" element={<RunDetailPage />} />
            <Route path="/investigations" element={<InvestigationsPage />} />
            <Route path="/investigations/:id" element={<InvestigationDetailPage />} />
            <Route path="/reports" element={<ReportsPage />} />
          </Route>
          <Route element={<RequireRole role="ADMIN"><Outlet /></RequireRole>}>
            <Route path="/users" element={<UsersPage />} />
            <Route path="/users/:id" element={<UserDetailPage />} />
          </Route>
        </Route>
      </Route>
      <Route element={<NotFoundRoute />}><Route path="*" element={<RouteMessage />} /></Route>
    </Routes>
  )
}
