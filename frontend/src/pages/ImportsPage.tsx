import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import type { FormEvent } from 'react'
import { Link, useParams } from 'react-router'
import { keys } from '../api/workflow'
import type { Batch, Source } from '../api/workflow'
import { SubmitButton } from '../components/FormControls'
import { Message, PageHeader } from '../components/PageElements'
import { ErrorMessage, Pager, QueryPanel, Table, time, useWorkflow } from '../components/Workflow'

export const sourceLabels = { INTERNAL: 'Internal payments', PROVIDER: 'Provider settlements' }
const headers: Record<Source, string> = {
  INTERNAL: 'reference,gross_amount,currency,payment_status,occurred_at',
  PROVIDER: 'reference,gross_amount,currency,provider_status,settled_at',
}

function UploadForm({ source }: { source: Source }) {
  const api = useWorkflow()
  const cache = useQueryClient()
  const [file, setFile] = useState<File>()
  const [validation, setValidation] = useState('')
  const upload = useMutation({ mutationFn: (selected: File) => api.upload(source, selected), onSuccess: () => {
    void cache.invalidateQueries({ queryKey: keys.batches })
  } })

  function submit(event: FormEvent) {
    event.preventDefault()
    if (upload.isPending) return
    if (!file || file.size === 0 || file.size > 5 * 1024 * 1024) {
      setValidation('Choose a nonempty CSV file up to 5 MiB.')
      return
    }
    setValidation('')
    upload.mutate(file)
  }

  return <section className="surface work-panel">
    <h2>{sourceLabels[source]}</h2>
    <p className="muted">{source === 'INTERNAL' ? 'Import your system’s gross payment records.' : 'Import gross settlement records from the provider.'}</p>
    <code className="csv-headers">{headers[source]}</code>
    <form className="workflow-form" onSubmit={submit}>
      <label>{sourceLabels[source]} CSV <input aria-label={`${sourceLabels[source]} CSV`} type="file" accept=".csv,text/csv" disabled={upload.isPending}
        onChange={(event) => { setFile(event.target.files?.[0]); setValidation(''); upload.reset() }} /></label>
      {file && <p className="muted">{file.name} · {file.size.toLocaleString()} bytes</p>}
      {validation && <Message kind="error">{validation}</Message>}
      <ErrorMessage error={upload.error} />
      {upload.data && <Message kind="success">{upload.data.status === 200 ? 'Identical file already imported. Reused batch.' : 'CSV imported.'}
        {' '}<Link to={`/imports/${upload.data.data.id}`}>View batch details</Link></Message>}
      <SubmitButton busy={upload.isPending} label={`Upload ${source === 'INTERNAL' ? 'internal' : 'provider'} CSV`} busyLabel="Processing CSV…" />
    </form>
  </section>
}

export function BatchRows({ rows }: { rows: Batch[] }) {
  if (!rows.length) return <p className="muted">No import batches to display.</p>
  return <Table label="Import batches" headers={['File', 'Source', 'Rows', 'Imported']}>
    {rows.map((batch) => <tr key={batch.id}>
      <td><Link to={`/imports/${batch.id}`}>{batch.originalName}</Link></td><td>{sourceLabels[batch.sourceType]}</td>
      <td>{batch.rowCount.toLocaleString()}</td><td>{time(batch.createdAt)}</td>
    </tr>)}
  </Table>
}

export function ImportsPage() {
  const api = useWorkflow()
  const [page, setPage] = useState(0)
  const [source, setSource] = useState<Source | ''>('')
  const query = useQuery({ queryKey: [...keys.batches, 'history', page, source],
    queryFn: ({ signal }) => api.batches(page, signal, source || undefined) })
  return <>
    <PageHeader title="Data imports" description="Upload synthetic UTF-8 files with up to 10,000 data rows and a 5 MiB file limit." />
    <div className="workflow-grid"><UploadForm source="INTERNAL" /><UploadForm source="PROVIDER" /></div>
    <section className="surface work-panel">
      <h2>Import history</h2>
      <label className="inline-filter">Source <select value={source} onChange={(event) => { setSource(event.target.value as Source | ''); setPage(0) }}>
        <option value="">All sources</option><option value="INTERNAL">Internal payments</option><option value="PROVIDER">Provider settlements</option>
      </select></label>
      <QueryPanel query={query}>{(data) => <><BatchRows rows={data.items} /><Pager data={data} change={setPage} /></>}</QueryPanel>
    </section>
  </>
}

export function ImportDetailPage() {
  const { id = '' } = useParams()
  const api = useWorkflow()
  const query = useQuery({ queryKey: keys.batch(id), queryFn: ({ signal }) => api.batch(id, signal) })
  return <>
    <PageHeader title="Import batch" description="Review the file metadata and fingerprint retained by the server." />
    <Link to="/imports">Back to data imports</Link>
    <section className="surface work-panel"><QueryPanel query={query}>{(batch) => <>
      <h2>{batch.originalName}</h2>
      <dl className="metadata">
        <div><dt>Batch ID</dt><dd>{batch.id}</dd></div><div><dt>Source</dt><dd>{sourceLabels[batch.sourceType]}</dd></div>
        <div><dt>Rows</dt><dd>{batch.rowCount}</dd></div><div><dt>Bytes</dt><dd>{batch.fileSize}</dd></div>
        <div><dt>Imported</dt><dd>{time(batch.createdAt)}</dd></div><div><dt>SHA-256</dt><dd>{batch.fileSha256}</dd></div>
      </dl>
    </>}</QueryPanel></section>
  </>
}
