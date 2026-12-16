import { ArrowRight, CircleHelp, ShieldAlert } from 'lucide-react'
import type { LucideIcon } from 'lucide-react'
import { Link } from 'react-router'
import { landingPath, workspacePages } from '../app/workspace'
import { useAuth } from '../auth/context'
import { PageHeader } from '../components/PageElements'

export function OverviewPage() {
  const operations = workspacePages.filter(({ path, role }) => role === 'OPERATOR' && path !== '/overview')

  return (
    <>
      <PageHeader title="Overview" description="Access the settlement operations available to your account." />
      <div className="overview-grid">
        {operations.map(({ path, title, description, icon: Icon }) => (
          <Link className="surface overview-link" to={path} key={path}>
            <span className="form-icon"><Icon size={21} aria-hidden /></span>
            <span><strong>{title}</strong><span className="muted">{description}</span></span>
            <ArrowRight className="overview-arrow" size={17} aria-hidden />
          </Link>
        ))}
      </div>
      <p className="pending-note">Financial workflows are pending integration.</p>
    </>
  )
}

export function PendingPage({ title, description, icon: Icon }: { title: string; description: string; icon: LucideIcon }) {
  return (
    <>
      <PageHeader title={title} description={description} />
      <section className="surface empty-state">
        <span className="form-icon"><Icon size={22} aria-hidden /></span>
        <h2>Integration pending</h2>
        <p className="muted">This workflow will be available in a later milestone.</p>
      </section>
    </>
  )
}

export function RouteMessage({ forbidden = false }: { forbidden?: boolean }) {
  const { account } = useAuth()
  const Icon = forbidden ? ShieldAlert : CircleHelp
  return (
    <section className="surface empty-state route-message">
      <span className="form-icon"><Icon size={22} aria-hidden /></span>
      <h1>{forbidden ? 'Access denied' : 'Page not found'}</h1>
      <p className="muted">{forbidden ? 'Your account does not have permission to open this page.' : 'Check the address or return to the workspace.'}</p>
      <Link className="button button-primary" to={account ? landingPath(account.role) : '/login'}>
        {account ? 'Return to workspace' : 'Go to sign in'}
      </Link>
    </section>
  )
}
