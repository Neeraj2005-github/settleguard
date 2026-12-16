import { useMutation, useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { Link } from 'react-router'
import { keys } from '../api/workflow'
import { PageHeader } from '../components/PageElements'
import { ErrorMessage, Pager, QueryPanel, Table, time, useWorkflow } from '../components/Workflow'

export function ReportDownload({ id }: { id: string }) {
  const api = useWorkflow()
  const download = useMutation({ mutationFn: () => api.report(id) })
  function save() {
    download.mutate(undefined, { onSuccess: ({ data, name }) => {
      const url = URL.createObjectURL(data)
      const anchor = document.createElement('a')
      anchor.href = url
      anchor.download = name
      document.body.append(anchor)
      try { anchor.click() } finally {
        anchor.remove()
        window.setTimeout(() => URL.revokeObjectURL(url), 1_000)
      }
    } })
  }
  return <div>
    <button type="button" className="button button-quiet" disabled={download.isPending} onClick={save}>
      {download.isPending ? 'Preparing CSV…' : 'Download CSV'}
    </button>
    <ErrorMessage error={download.error} />
  </div>
}

export function ReportsPage() {
  const api = useWorkflow()
  const [page, setPage] = useState(0)
  const query = useQuery({ queryKey: [...keys.runs, 'history', page], queryFn: ({ signal }) => api.runs(page, signal) })
  return <>
    <PageHeader title="Reports" description="Download the full results of a completed reconciliation run." />
    <section className="surface work-panel"><QueryPanel query={query}>{(data) => <>
      {data.items.length === 0 ? <p className="muted">Complete a <Link to="/reconciliation/new">reconciliation</Link> to download its report.</p>
        : <Table label="Available reports" headers={['Run', 'Reporting window', 'Completed', 'Actions']}>
          {data.items.map((run) => <tr key={run.id}><td><Link to={`/reconciliation/${run.id}`}>{run.id}</Link></td>
            <td>{time(run.windowStart)} to {time(run.windowEnd)}</td><td>{time(run.completedAt)}</td><td><ReportDownload id={run.id} /></td></tr>)}
        </Table>}
      <Pager data={data} change={setPage} />
    </>}</QueryPanel></section>
  </>
}
