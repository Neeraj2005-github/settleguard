import type { ReactNode } from 'react'
import { useAuth } from '../auth/context'
import { toApiError } from '../api/client'
import type { Money, Page } from '../api/workflow'
import { workflow } from '../api/workflow'
import { Message } from './PageElements'

export function useWorkflow() {
  const { api } = useAuth()
  if (!api) throw new Error('Authenticated API required')
  return workflow(api)
}

const moneyGroups = new Intl.NumberFormat('en-IN', { maximumFractionDigits: 0 })

export function formatMoney(value: Money): string {
  const parts = typeof value === 'string' ? /^(-?)(\d+)\.(\d{2})$/.exec(value) : null
  if (!parts?.[2]) return '—'
  return `${parts[1]}${moneyGroups.format(BigInt(parts[2]))}.${parts[3]} INR`
}

const utc = new Intl.DateTimeFormat('en-GB', { dateStyle: 'medium', timeStyle: 'short', timeZone: 'UTC' })

export function time(value: string) {
  return `${utc.format(new Date(value))} UTC`
}

const problems: Record<string, string> = {
  INVALID_CSV: 'Correct the CSV fields listed below and upload the file again.',
  FILE_TOO_LARGE: 'Choose a CSV file no larger than 5 MiB.',
  INVALID_WINDOW: 'Check that the reporting window has a valid UTC start and end.',
  WRONG_BATCH_TYPE: 'Choose an internal payment batch and a provider batch.',
  ASSIGNEE_INACTIVE: 'That operator is no longer eligible for assignment.',
  NO_CHANGES: 'Choose a different operator or action before saving.',
  INVALID_TRANSITION: 'This transition is unavailable for the current status.',
  RESULT_NOT_INVESTIGABLE: 'This result cannot be opened as a case.',
  USERNAME_EXISTS: 'That username is already in use.',
  INVALID_REPORT: 'The server did not return a CSV report.',
  NETWORK_ERROR: 'Could not reach the server. Check your connection.',
  TIMEOUT: 'The request timed out. Check the current state before trying again.',
}

export function ErrorMessage({ error }: { error: unknown }) {
  if (!error) return null
  const failure = toApiError(error)
  if (failure.code === 'CANCELED') return null
  const fallback = failure.status === 403 ? 'Your account cannot perform this action.'
    : failure.status === 404 ? 'This record is unavailable.'
      : failure.status === 400 ? 'Review the submitted values.' : 'The request could not be completed.'
  return <>
    <Message kind="error">{problems[failure.code] ?? fallback}</Message>
    {failure.issues.length > 0 && <ul className="validation-list" aria-label="CSV validation errors">
      {failure.issues.map((issue, index) => <li key={`${issue.code}-${index}`}>
        {issue.row != null && <>Row {issue.row} · </>}{issue.field && <strong>{issue.field} · </strong>}{issue.reason}
      </li>)}
    </ul>}
  </>
}

export function QueryPanel<T>({ query, children }: {
  query: { data: T | undefined; error: unknown; isFetching: boolean; refetch: () => unknown }; children: (data: T) => ReactNode
}) {
  return <>
    {query.error && <><ErrorMessage error={query.error} /><button type="button" className="button button-quiet" onClick={() => void query.refetch()}>Try again</button></>}
    {query.isFetching && <p className="muted" role="status">{query.data === undefined ? 'Loading…' : 'Refreshing…'}</p>}
    {query.data !== undefined && children(query.data)}
  </>
}

export function Pager({ data, change }: { data: Page<unknown>; change: (page: number) => void }) {
  return <nav className="pagination" aria-label="Pagination">
    <button type="button" className="button button-quiet" disabled={data.page === 0} onClick={() => change(data.page - 1)}>Previous</button>
    <span>{data.totalPages ? `Page ${data.page + 1} of ${data.totalPages}` : '0 pages'} · {data.totalElements} total</span>
    <button type="button" className="button button-quiet" disabled={data.page + 1 >= data.totalPages} onClick={() => change(data.page + 1)}>Next</button>
  </nav>
}

export function Table({ label, headers, children }: { label: string; headers: string[]; children: ReactNode }) {
  return <div className="table-scroll" tabIndex={0} role="region" aria-label={label}>
    <table><thead><tr>{headers.map((header) => <th key={header} scope="col">{header}</th>)}</tr></thead><tbody>{children}</tbody></table>
  </div>
}
