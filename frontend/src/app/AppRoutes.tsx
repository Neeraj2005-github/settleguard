import { lazy, Suspense, type ReactNode } from 'react'
import { Navigate, Outlet, Route, Routes, useLocation } from 'react-router'
import { useAuth } from '../auth/context'
import type { Role } from '../auth/contracts'
import { AppShell } from '../layouts/AppShell'
import { LoginPage } from '../pages/LoginPage'
import { landingPath, workspacePages } from './workspace'

const AccountPage = lazy(() => import('../pages/AccountPage').then((module) => ({ default: module.AccountPage })))
const workspace = () => import('../pages/WorkspacePages')
const OverviewPage = lazy(() => workspace().then((module) => ({ default: module.OverviewPage })))
const RouteMessage = lazy(() => workspace().then((module) => ({ default: module.RouteMessage })))
const imports = () => import('../pages/ImportsPage')
const ImportsPage = lazy(() => imports().then((module) => ({ default: module.ImportsPage })))
const ImportDetailPage = lazy(() => imports().then((module) => ({ default: module.ImportDetailPage })))
const reconciliations = () => import('../pages/ReconciliationPages')
const ReconciliationPage = lazy(() => reconciliations().then((module) => ({ default: module.ReconciliationPage })))
const ReconciliationCreatePage = lazy(() => reconciliations().then((module) => ({ default: module.ReconciliationCreatePage })))
const RunDetailPage = lazy(() => reconciliations().then((module) => ({ default: module.RunDetailPage })))
const investigations = () => import('../pages/InvestigationsPages')
const InvestigationsPage = lazy(() => investigations().then((module) => ({ default: module.InvestigationsPage })))
const InvestigationDetailPage = lazy(() => investigations().then((module) => ({ default: module.InvestigationDetailPage })))
const ReportsPage = lazy(() => import('../pages/ReportsPage').then((module) => ({ default: module.ReportsPage })))
const users = () => import('../pages/UsersPage')
const UsersPage = lazy(() => users().then((module) => ({ default: module.UsersPage })))
const UserDetailPage = lazy(() => users().then((module) => ({ default: module.UserDetailPage })))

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
    <Suspense fallback={<div role="status" className="route-message">Loading page…</div>}><Routes>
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
    </Routes></Suspense>
  )
}
