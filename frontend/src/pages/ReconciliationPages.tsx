import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import type { FormEvent } from 'react'
import { Link, useLocation, useNavigate, useParams } from 'react-router'
import { categories, keys } from '../api/workflow'
import type { Batch, Category, Run, RunItem, Source } from '../api/workflow'
import { Evidence } from '../components/Evidence'
import { SubmitButton, TextField } from '../components/FormControls'
import { Message, PageHeader } from '../components/PageElements'
import { ErrorMessage, formatMoney, Pager, QueryPanel, Table, time, useWorkflow } from '../components/Workflow'
import { sourceLabels } from './ImportsPage'
import { ReportDownload } from './ReportsPage'

export function RunRows({ rows }: { rows: RunItem[] }) {
  if (rows.length === 0) return <p className="muted">No completed runs. <Link to="/reconciliation/new">Start reconciliation</Link>.</p>
  return <Table label="Completed runs" headers={['Run ID', 'Reporting window', 'Completed']}>
    {rows.map((run) => <tr key={run.id}><td><Link to={`/reconciliation/${run.id}`}>{run.id}</Link></td>
      <td>{time(run.windowStart)} to {time(run.windowEnd)}</td><td>{time(run.completedAt)}</td></tr>)}
  </Table>
}

export function RunSummary({ run }: { run: Run }) {
  return <>
    <dl className="summary-grid">
      <div><dt>Canonical references</dt><dd>{run.totalReferences.toLocaleString()}</dd></div>
      {(Object.keys(categories) as Category[]).map((category) => <div key={category} className={category === 'MATCHED' ? 'summary-positive' : ''}>
        <dt>{categories[category]}</dt><dd>{run.counts[category].toLocaleString()}</dd>
      </div>)}
    </dl>
  </>
}

export function ReconciliationPage() {
  const api = useWorkflow()
  const [page, setPage] = useState(0)
  const query = useQuery({ queryKey: [...keys.runs, 'history', page], queryFn: ({ signal }) => api.runs(page, signal) })
  return <>
    <PageHeader title="Reconciliation" description="Compare imported batches and reopen completed runs." />
    <Link className="button button-primary" to="/reconciliation/new">Start reconciliation</Link>
    <section className="surface work-panel"><h2>Run history</h2><QueryPanel query={query}>{(data) => <>
      <RunRows rows={data.items} /><Pager data={data} change={setPage} />
    </>}</QueryPanel></section>
  </>
}

function BatchPicker({ source, value, onChange, disabled }: {
  source: Source; value: Batch | undefined; onChange: (batch: Batch | undefined) => void; disabled: boolean
}) {
  const api = useWorkflow()
  const [page, setPage] = useState(0)
  const query = useQuery({ queryKey: [...keys.batches, 'picker', source, page], queryFn: ({ signal }) => api.batches(page, signal, source) })
  return <QueryPanel query={query}>{(data) => {
    const options = value && !data.items.some((batch) => batch.id === value.id) ? [value, ...data.items] : data.items
    return <>
      <label>{sourceLabels[source]} batch <select disabled={disabled} value={value?.id ?? ''}
        onChange={(event) => onChange(options.find((batch) => batch.id === event.target.value))}>
        <option value="">Choose a batch</option>
        {options.map((batch) => <option value={batch.id} key={batch.id}>{batch.originalName} · {batch.rowCount} rows · {time(batch.createdAt)} · {batch.id.slice(0, 8)}</option>)}
      </select></label>
      {data.totalElements === 0 && <p className="muted">Upload a file in <Link to="/imports">Data imports</Link> first.</p>}
      {data.totalPages > 1 && <Pager data={data} change={setPage} />}
      {value && <p className="muted">{value.rowCount} rows · {value.fileSize.toLocaleString()} bytes · <Link to={`/imports/${value.id}`}>Batch details</Link></p>}
    </>
  }}</QueryPanel>
}

export function utcWindowValue(value: string): string | undefined {
  const parts = /^(\d{4}-\d{2}-\d{2}T\d{2}:\d{2})(?::(\d{2})(?:\.(\d{1,3}))?)?$/.exec(value)
  if (!parts || value.startsWith('0000')) return undefined
  const expected = `${parts[1]}:${parts[2] ?? '00'}.${(parts[3] ?? '').padEnd(3, '0')}Z`
  const date = new Date(expected)
  if (Number.isNaN(date.getTime())) return undefined
  const iso = date.toISOString()
  return iso === expected ? iso : undefined
}

export function ReconciliationCreatePage() {
  const api = useWorkflow()
  const cache = useQueryClient()
  const navigate = useNavigate()
  const [internal, setInternal] = useState<Batch>()
  const [provider, setProvider] = useState<Batch>()
  const [start, setStart] = useState('')
  const [end, setEnd] = useState('')
  const [validation, setValidation] = useState('')
  const create = useMutation({ mutationFn: api.startRun })

  function submit(event: FormEvent) {
    event.preventDefault()
    if (create.isPending) return
    const windowStart = utcWindowValue(start)
    const windowEnd = utcWindowValue(end)
    if (!internal || !provider || !windowStart || !windowEnd || windowEnd <= windowStart) {
      setValidation('Choose both batches and a valid UTC end later than the start.')
      return
    }
    setValidation('')
    create.mutate({ internalBatchId: internal.id, providerBatchId: provider.id, windowStart, windowEnd }, {
      onSuccess: (response) => {
        cache.setQueryData(keys.run(response.data.id), response.data)
        void cache.invalidateQueries({ queryKey: keys.runs })
        void navigate(`/reconciliation/${response.data.id}`, { state: { replay: response.status === 200 } })
      },
    })
  }

  return <>
    <PageHeader title="Start reconciliation" description="Choose the batches and UTC reporting window for the comparison." />
    <form className="surface work-panel workflow-form" onSubmit={submit} noValidate>
      <BatchPicker source="INTERNAL" value={internal} onChange={setInternal} disabled={create.isPending} />
      <BatchPicker source="PROVIDER" value={provider} onChange={setProvider} disabled={create.isPending} />
      <div className="workflow-grid">
        <TextField label="Window start (UTC)" type="datetime-local" value={start} onChange={(event) => setStart(event.target.value)} disabled={create.isPending} />
        <TextField label="Window end (UTC)" type="datetime-local" value={end} onChange={(event) => setEnd(event.target.value)} disabled={create.isPending} />
      </div>
      <p className="muted">The start is inclusive and the end is exclusive. Retrying the same batches and window reuses a completed run.</p>
      {validation && <Message kind="error">{validation}</Message>}<ErrorMessage error={create.error} />
      <SubmitButton busy={create.isPending} label="Run reconciliation" busyLabel="Reconciling…" />
    </form>
  </>
}

function BatchLabel({ id }: { id: string }) {
  const api = useWorkflow()
  const query = useQuery({ queryKey: keys.batch(id), queryFn: ({ signal }) => api.batch(id, signal) })
  return <Link to={`/imports/${id}`}>{query.data?.originalName ?? id}</Link>
}

export function RunDetailPage() {
  const { id = '' } = useParams()
  const { state } = useLocation()
  const api = useWorkflow()
  const cache = useQueryClient()
  const navigate = useNavigate()
  const [page, setPage] = useState(0)
  const [category, setCategory] = useState<Category | ''>('')
  const detail = useQuery({ queryKey: keys.run(id), queryFn: ({ signal }) => api.run(id, signal) })
  const results = useQuery({ queryKey: [...keys.run(id), 'results', page, category], enabled: !!detail.data,
    queryFn: ({ signal }) => api.results(id, page, signal, category || undefined) })
  const open = useMutation({ mutationFn: api.openCase })
  return <>
    <PageHeader title="Reconciliation run" description="Inspect findings and the evidence recorded for this comparison." />
    <Link to="/reconciliation">Back to run history</Link>
    {typeof state?.replay === 'boolean' && <Message kind="success">{state.replay ? 'Reused the existing completed run.' : 'Reconciliation completed.'}</Message>}
    <QueryPanel query={detail}>{(run) => <>
      <section className="surface work-panel"><div className="section-title"><h2>Run summary</h2><ReportDownload id={id} /></div>
        <dl className="metadata">
          <div><dt>Run ID</dt><dd>{run.id}</dd></div><div><dt>Rule version</dt><dd>{run.ruleVersion}</dd></div>
          <div><dt>Status</dt><dd>Completed</dd></div><div><dt>Completed</dt><dd>{time(run.completedAt)}</dd></div>
          <div><dt>Created</dt><dd>{time(run.createdAt)}</dd></div>
          <div><dt>Window</dt><dd>{time(run.windowStart)} to {time(run.windowEnd)}</dd></div>
          <div><dt>Internal batch</dt><dd><BatchLabel id={run.internalBatchId} /> · {run.internalRows} eligible rows</dd></div>
          <div><dt>Provider batch</dt><dd><BatchLabel id={run.providerBatchId} /> · {run.providerRows} eligible rows</dd></div>
        </dl><RunSummary run={run} />
      </section>
      <section className="surface work-panel">
        <h2>Results</h2>
        <label className="inline-filter">Category <select value={category} onChange={(event) => { setCategory(event.target.value as Category | ''); setPage(0) }}>
          <option value="">All categories</option>
          {(Object.keys(categories) as Category[]).map((value) => <option key={value} value={value}>{categories[value]}</option>)}
        </select></label>
        <ErrorMessage error={open.error} />
        <QueryPanel query={results}>{(data) => <>
          {data.items.length === 0 ? <p className="muted">No results on this page.</p>
            : <div className="result-list">{data.items.map((result) => <details key={result.id}>
              <summary><strong>{result.reference}</strong><span className={result.category === 'MATCHED' ? 'status-positive' : 'status-review'}>{categories[result.category]}</span>
                <span>{formatMoney(result.amountDelta)}</span><span className="muted">Evidence</span></summary>
              <Evidence result={result} ruleVersion={run.ruleVersion} />
              {result.category !== 'MATCHED' && result.category !== 'INVALID_RECORD' && <button className="button button-primary" type="button" disabled={open.isPending}
                onClick={() => open.mutate(result.id, { onSuccess: (response) => {
                  void cache.invalidateQueries({ queryKey: keys.cases })
                  void navigate(`/investigations/${response.data.id}`, { state: { replay: response.status === 200 } })
                } })}>Open investigation</button>}
            </details>)}</div>}
          <Pager data={data} change={setPage} />
        </>}</QueryPanel>
      </section>
    </>}</QueryPanel>
  </>
}
