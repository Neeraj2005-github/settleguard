import { CircleHelp, ShieldAlert } from 'lucide-react'
import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { Link } from 'react-router'
import { landingPath } from '../app/workspace'
import { useAuth } from '../auth/context'
import { PageHeader } from '../components/PageElements'
import { keys } from '../api/workflow'
import { QueryPanel, time, useWorkflow } from '../components/Workflow'
import { BatchRows } from './ImportsPage'
import { CaseRows } from './InvestigationsPages'
import { RunRows, RunSummary } from './ReconciliationPages'

export function OverviewPage() {
  const api = useWorkflow()
  const [selection, setSelection] = useState('')
  const runs = useQuery({ queryKey: [...keys.runs, 'recent'], queryFn: ({ signal }) => api.runs(0, signal, 5) })
  const batches = useQuery({ queryKey: [...keys.batches, 'recent'], queryFn: ({ signal }) => api.batches(0, signal, undefined, 5) })
  const cases = useQuery({ queryKey: [...keys.cases, 'recent'], queryFn: ({ signal }) => api.cases(0, signal, undefined, 5) })
  const selected = selection || runs.data?.items[0]?.id || ''
  const run = useQuery({ queryKey: keys.run(selected), enabled: !!selected, queryFn: ({ signal }) => api.run(selected, signal) })

  return (
    <>
      <PageHeader title="Overview" description="Review recent settlement work and start your next reconciliation." />
      <div className="actions">
        <Link className="button button-primary" to="/imports">Import data</Link>
        <Link className="button button-quiet" to="/reconciliation/new">Start reconciliation</Link>
        <Link className="button button-quiet" to="/investigations">View investigations</Link>
      </div>
      <section className="surface work-panel"><h2>Recent reconciliation runs</h2>
        <QueryPanel query={runs}>{(data) => <>
          <RunRows rows={data.items} />
          {data.items.length > 0 && <label className="inline-filter">Selected recent run <select value={selected} onChange={(event) => setSelection(event.target.value)}>
            {data.items.map((item) => <option value={item.id} key={item.id}>{time(item.completedAt)} · {item.id.slice(0, 8)}</option>)}
          </select></label>}
        </>}</QueryPanel>
        {selected && <QueryPanel query={run}>{(summary) => <><h3>Selected run summary</h3><RunSummary run={summary} /></>}</QueryPanel>}
      </section>
      <section className="surface work-panel"><h2>Recent import batches</h2><QueryPanel query={batches}>{(data) => <BatchRows rows={data.items} />}</QueryPanel></section>
      <section className="surface work-panel"><h2>Recently updated cases</h2><QueryPanel query={cases}>{(data) => <CaseRows rows={data.items} />}</QueryPanel></section>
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
