import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useId, useState } from 'react'
import type { FormEvent } from 'react'
import { Link, useLocation, useParams } from 'react-router'
import { toApiError } from '../api/client'
import { caseLabels, keys } from '../api/workflow'
import type { Audit, CaseDetail, CaseItem, CasePatch, Status } from '../api/workflow'
import { useAuth } from '../auth/context'
import { Evidence } from '../components/Evidence'
import { SubmitButton } from '../components/FormControls'
import { Message, PageHeader } from '../components/PageElements'
import { ErrorMessage, Pager, QueryPanel, Table, time, useWorkflow } from '../components/Workflow'

export function CaseRows({ rows }: { rows: CaseItem[] }) {
  if (rows.length === 0) return <p className="muted">No cases to display. Open a case from a reconciliation finding.</p>
  return <Table label="Investigations" headers={['Reference', 'Case ID', 'Status', 'Assignee ID', 'Version', 'Updated']}>
    {rows.map((item) => <tr key={item.id}>
      <td><Link to={`/investigations/${item.id}`}>{item.reference}</Link></td><td>{item.id}</td>
      <td>{caseLabels[item.status]}</td><td>{item.assigneeId ?? 'Unassigned'}</td><td>{item.version}</td><td>{time(item.updatedAt)}</td>
    </tr>)}
  </Table>
}

export function InvestigationsPage() {
  const api = useWorkflow()
  const [page, setPage] = useState(0)
  const [status, setStatus] = useState<Status | ''>('')
  const query = useQuery({ queryKey: [...keys.cases, 'history', page, status],
    queryFn: ({ signal }) => api.cases(page, signal, status || undefined) })
  return <>
    <PageHeader title="Investigations" description="Reopen a case and review its evidence, notes and audit history." />
    <section className="surface work-panel">
      <label className="inline-filter">Status <select value={status} onChange={(event) => { setStatus(event.target.value as Status | ''); setPage(0) }}>
        <option value="">All statuses</option>
        {(Object.keys(caseLabels) as Status[]).map((value) => <option value={value} key={value}>{caseLabels[value]}</option>)}
      </select></label>
      <QueryPanel query={query}>{(data) => <><CaseRows rows={data.items} /><Pager data={data} change={setPage} /></>}</QueryPanel>
    </section>
  </>
}

const nextStatus: Record<Status, { status: Status; action: string; reason: boolean }> = {
  OPEN: { status: 'IN_REVIEW', action: 'Move to review', reason: false },
  IN_REVIEW: { status: 'RESOLVED', action: 'Resolve case', reason: true },
  RESOLVED: { status: 'REOPENED', action: 'Reopen case', reason: true },
  REOPENED: { status: 'IN_REVIEW', action: 'Move to review', reason: false },
}

type Edit = { patch: Omit<CasePatch, 'expectedVersion'> } | { body: string }

function CaseEditor({ detail, refresh, refreshing }: { detail: CaseDetail; refresh: () => Promise<unknown>; refreshing: boolean }) {
  const api = useWorkflow()
  const cache = useQueryClient()
  const noteId = useId()
  const reasonId = useId()
  const [version, setVersion] = useState(detail.version)
  const [rejected, setRejected] = useState(false)
  const [assignee, setAssignee] = useState<string | null>(null)
  const [directoryPage, setDirectoryPage] = useState(0)
  const [reason, setReason] = useState('')
  const [note, setNote] = useState('')
  const [validation, setValidation] = useState('')
  const directory = useQuery({ queryKey: [...keys.assignees, directoryPage], queryFn: ({ signal }) => api.assignees(directoryPage, signal) })
  const transition = nextStatus[detail.status]
  const chosen = assignee ?? detail.assigneeId ?? ''
  const conflict = rejected || version !== detail.version

  const save = useMutation({ mutationFn: async (edit: Edit) => {
    if (!Number.isSafeInteger(version)) throw new Error('Case version exceeds supported precision')
    if ('patch' in edit) return (await api.patchCase(detail.id, { expectedVersion: version, ...edit.patch })).data
    const added = await api.addNote(detail.id, version, edit.body)
    return { version: added.data.caseVersion }
  }, retry: false })

  function submit(event: FormEvent, edit: Edit) {
    event.preventDefault()
    if (save.isPending || conflict || refreshing) return
    setValidation('')
    save.mutate(edit, {
      onSuccess: (current) => {
        cache.setQueryData<CaseDetail>(keys.case(detail.id), (previous) => previous && { ...previous, ...current })
        setVersion(current.version)
        if ('body' in edit) setNote('')
        else if (edit.patch.status) setReason('')
        else setAssignee(null)
        void cache.invalidateQueries({ queryKey: keys.case(detail.id) })
        void cache.invalidateQueries({ queryKey: keys.cases })
      },
      onError: (failure) => {
        if (toApiError(failure).code === 'STALE_VERSION') {
          setRejected(true)
          void cache.invalidateQueries({ queryKey: keys.case(detail.id) })
        }
      },
    })
  }

  return <>
    {conflict && <div className="surface work-panel" role="alert">
      <h2>Case version conflict</h2>
      <p>Another operator updated this case. Your draft is preserved. Review the latest status, version and audit entries before applying it.</p>
      <p>Draft version {version} · Loaded version {detail.version}</p>
      <div className="actions">
        <button type="button" className="button button-quiet" disabled={refreshing} onClick={() => void refresh()}>Refresh case</button>
        <button type="button" className="button button-primary" disabled={refreshing || detail.version <= version}
          onClick={() => { setVersion(detail.version); setRejected(false); save.reset() }}>I reviewed version {detail.version}</button>
      </div>
    </div>}
    <section className="surface work-panel">
      <h2>Case actions</h2>
      {(!conflict || toApiError(save.error).code !== 'STALE_VERSION') && <ErrorMessage error={save.error} />}
      {validation && <Message kind="error">{validation}</Message>}
      <div className="workflow-grid">
        <form className="workflow-form" onSubmit={(event) => submit(event, { patch: { assigneeId: chosen || null } })}>
          <QueryPanel query={directory}>{(data) => <>
            <label>Eligible operator <select value={chosen} onChange={(event) => setAssignee(event.target.value)}>
              <option value="">Unassigned</option>
              {chosen && !data.items.some(({ id }) => id === chosen) && <option value={chosen}>{chosen}</option>}
              {data.items.map(({ id, username }) => <option key={id} value={id}>{username}</option>)}
            </select></label>
            {data.totalPages > 1 && <Pager data={data} change={setDirectoryPage} />}
            <button type="submit" className="button button-primary" disabled={save.isPending || conflict || refreshing || chosen === (detail.assigneeId ?? '')}>Save assignment</button>
          </>}</QueryPanel>
        </form>
        <form className="workflow-form" onSubmit={(event) => {
          if (transition.reason && !reason.trim()) {
            event.preventDefault()
            setValidation('Enter the reason for this transition.')
            return
          }
          submit(event, { patch: { status: transition.status, reason: transition.reason ? reason.trim() : undefined } })
        }}>
          <p className="muted">{caseLabels[detail.status]} → {caseLabels[transition.status]}</p>
          {transition.reason && <div className="field">
            <label htmlFor={reasonId}>Transition reason</label>
            <textarea id={reasonId} required maxLength={500} value={reason} onChange={(event) => setReason(event.target.value)} />
          </div>}
          <button type="submit" className="button button-primary" disabled={save.isPending || conflict || refreshing}>{transition.action}</button>
        </form>
      </div>
      <p className="muted">Resolution records the investigation outcome. The original reconciliation result remains available as evidence.</p>
    </section>
    <form className="surface work-panel workflow-form" onSubmit={(event) => {
      if (!note.trim()) { event.preventDefault(); setValidation('Enter a nonblank note.'); return }
      submit(event, { body: note.trim() })
    }}>
      <h2>Add case note</h2>
      <div className="field">
        <label htmlFor={noteId}>Note</label>
        <textarea id={noteId} required maxLength={2000} value={note} onChange={(event) => setNote(event.target.value)} />
      </div>
      {conflict || refreshing ? <p className="muted">Review the loaded case version before adding this note.</p>
        : <SubmitButton busy={save.isPending} label="Add note" busyLabel="Saving…" />}
      {note.length > 0 && <p className="muted">{note.length} / 2,000 characters</p>}
    </form>
  </>
}

const eventNames: Record<Audit['action'], string> = { CASE_OPENED: 'Case opened', CASE_UPDATED: 'Case updated', NOTE_ADDED: 'Note added' }
const snapshotLabels: Record<string, string> = { status: 'Status', assigneeId: 'Assignee ID', resolutionReason: 'Resolution reason',
  reason: 'Transition reason', noteId: 'Note ID', resultId: 'Result ID' }

function Snapshot({ state }: { state: Audit['beforeState'] }) {
  if (!state) return <span>—</span>
  return <dl className="snapshot">{Object.entries(state).map(([field, value]) => <div key={field}>
    <dt>{snapshotLabels[field] ?? field}</dt><dd>{value ?? '—'}</dd></div>)}</dl>
}

function CaseHistory({ id }: { id: string }) {
  const api = useWorkflow()
  const { account } = useAuth()
  const [notesPage, setNotesPage] = useState(0)
  const [auditPage, setAuditPage] = useState(0)
  const notes = useQuery({ queryKey: [...keys.case(id), 'notes', notesPage], queryFn: ({ signal }) => api.notes(id, notesPage, signal) })
  const audit = useQuery({ queryKey: [...keys.case(id), 'audit', auditPage], queryFn: ({ signal }) => api.audit(id, auditPage, signal) })
  const actor = (value: string) => value === account?.id ? account.username : value
  return <>
    <section className="surface work-panel"><h2>Notes</h2><QueryPanel query={notes}>{(data) => <>
      {data.items.length ? <ul className="notes-list">{data.items.map((note) => <li key={note.id}>
        <strong>{actor(note.authorId)}</strong> · <time dateTime={note.createdAt}>{time(note.createdAt)}</time><p>{note.body}</p>
      </li>)}</ul> : <p className="muted">No notes yet.</p>}
      <Pager data={data} change={setNotesPage} />
    </>}</QueryPanel></section>
    <section className="surface work-panel"><h2>Audit history</h2>
      <p className="muted">Append-only through the application, ordered by case version.</p>
      <QueryPanel query={audit}>{(data) => <>
        {data.items.length ? <Table label="Audit events" headers={['Version', 'Event', 'Actor', 'Time', 'Previous values', 'New values']}>
          {data.items.map((event) => <tr key={event.id}><td>{event.caseVersion}</td><td>{eventNames[event.action]}</td>
            <td>{actor(event.actorId)}</td><td>{time(event.createdAt)}</td><td><Snapshot state={event.beforeState} /></td><td><Snapshot state={event.afterState} /></td></tr>)}
        </Table> : <p className="muted">No audit events on this page.</p>}
        <Pager data={data} change={setAuditPage} />
      </>}</QueryPanel>
    </section>
  </>
}

export function InvestigationDetailPage() {
  const { id = '' } = useParams()
  const { state } = useLocation()
  const api = useWorkflow()
  const query = useQuery({ queryKey: keys.case(id), refetchOnWindowFocus: false, refetchOnReconnect: false,
    queryFn: ({ signal }) => api.case(id, signal) })
  return <>
    <PageHeader title="Investigation case" description="Review original evidence and record investigation decisions." />
    <Link to="/investigations">Back to investigations</Link>
    {typeof state?.replay === 'boolean' && <Message kind="success">{state.replay ? 'Opened the existing case.' : 'Investigation opened.'}</Message>}
    <QueryPanel query={query}>{(detail) => <>
      <section className="surface work-panel"><h2>{detail.finding?.result.reference ?? 'Case detail'}</h2>
        <dl className="metadata">
          <div><dt>Case ID</dt><dd>{detail.id}</dd></div><div><dt>Status</dt><dd>{caseLabels[detail.status]}</dd></div>
          <div><dt>Case version</dt><dd>{detail.version}</dd></div><div><dt>Assignee ID</dt><dd>{detail.assigneeId ?? 'Unassigned'}</dd></div>
          <div><dt>Updated</dt><dd>{time(detail.updatedAt)}</dd></div><div><dt>Resolution</dt><dd>{detail.resolutionReason ?? '—'}</dd></div>
        </dl>
      </section>
      <CaseEditor key={id} detail={detail} refresh={query.refetch} refreshing={query.isFetching} />
      {detail.finding && <section className="surface work-panel"><div className="section-title"><h2>Reconciliation evidence</h2>
        <Link to={`/reconciliation/${detail.finding.runId}`}>View run</Link></div>
        <Evidence result={detail.finding.result} ruleVersion={detail.finding.ruleVersion} />
      </section>}
      <CaseHistory key={id} id={id} />
    </>}</QueryPanel>
  </>
}
