import type { AxiosInstance } from 'axios'
import { ApiError } from './client'

export type Source = 'INTERNAL' | 'PROVIDER'
export type Money = string | null
export type Status = 'OPEN' | 'IN_REVIEW' | 'RESOLVED' | 'REOPENED'
export interface Page<T> { items: T[]; page: number; size: number; totalElements: number; totalPages: number }
export interface Batch {
  id: string; sourceType: Source; originalName: string; fileSha256: string; fileSize: number; rowCount: number; createdAt: string
}
export interface RunRequest { internalBatchId: string; providerBatchId: string; windowStart: string; windowEnd: string }
export interface RunItem extends RunRequest { id: string; completedAt: string; ruleVersion: string }
export const categories = {
  MATCHED: 'Matched', MISSING_INTERNAL: 'Missing internal', MISSING_EXTERNAL: 'Missing provider',
  AMOUNT_MISMATCH: 'Amount mismatch', STATUS_MISMATCH: 'Status mismatch', DUPLICATE_REFERENCE: 'Duplicate reference',
  AMBIGUOUS: 'Ambiguous', INVALID_RECORD: 'Invalid record',
} as const
export type Category = keyof typeof categories
export const caseLabels: Record<Status, string> = { OPEN: 'Open', IN_REVIEW: 'In review', RESOLVED: 'Resolved', REOPENED: 'Reopened' }
export interface Run extends RunItem {
  createdAt: string; internalRows: number; providerRows: number; totalReferences: number; counts: Record<Category, number>
}
export interface Candidate { id: string; rowNumber: number }
export interface Result {
  id: string; ordinal: number; reference: string; category: Category; ruleCode: string; explanation: string
  expectedAmount: Money; actualAmount: Money; amountDelta: Money; expectedStatus: string | null; actualStatus: string | null
  mismatches: string[]; internalCandidates: Candidate[]; providerCandidates: Candidate[]
}
export interface CaseItem {
  id: string; reference: string; status: Status; assigneeId: string | null; version: number; updatedAt: string
}
export interface CaseDetail {
  id: string; resultId: string; status: Status; assigneeId: string | null; resolutionReason: string | null
  version: number; createdAt: string; updatedAt: string
  finding?: { runId: string; ruleVersion: string; result: Result }
}
export interface CasePatch { expectedVersion: number; status?: Status; assigneeId?: string | null; reason?: string }
export interface Note { id: string; authorId: string; body: string; createdAt: string }
type Snapshot = Record<string, string | number | null>
export interface Audit {
  id: string; actorId: string; action: 'CASE_OPENED' | 'CASE_UPDATED' | 'NOTE_ADDED'; caseVersion: number
  beforeState: Snapshot | null; afterState: Snapshot; createdAt: string
}
export interface Assignee { id: string; username: string }
export interface User extends Assignee { role: 'ADMIN' | 'OPERATOR'; active: boolean; createdAt: string; updatedAt: string }

export const keys = {
  batches: ['batches'] as const, batch: (id: string) => ['batch', id] as const,
  runs: ['runs'] as const, run: (id: string) => ['run', id] as const,
  cases: ['cases'] as const, case: (id: string) => ['case', id] as const,
  users: ['users'] as const, assignees: ['assignees'] as const,
}

export function workflow(api: AxiosInstance) {
  function get<T>(path: string, signal: AbortSignal, params?: object) {
    return api.get<T>(path, { signal, params }).then(({ data }) => data)
  }

  return {
    batches: (page: number, signal: AbortSignal, sourceType?: Source, size = 25) =>
      get<Page<Batch>>('/imports', signal, { page, size, sourceType }),
    batch: (id: string, signal: AbortSignal) => get<Batch>(`/imports/${id}`, signal),
    upload(source: Source, file: File) {
      const form = new FormData()
      form.append('file', file)
      return api.post<Batch>(`/imports/${source.toLowerCase()}`, form, { timeout: 60_000 })
    },
    runs: (page: number, signal: AbortSignal, size = 25) => get<Page<RunItem>>('/reconciliations', signal, { page, size }),
    run: (id: string, signal: AbortSignal) => get<Run>(`/reconciliations/${id}`, signal),
    startRun: (request: RunRequest) => api.post<Run>('/reconciliations', request, { timeout: 120_000 }),
    results: (id: string, page: number, signal: AbortSignal, category?: Category) =>
      get<Page<Result>>(`/reconciliations/${id}/results`, signal, { page, category }),
    cases: (page: number, signal: AbortSignal, status?: Status, size = 25) =>
      get<Page<CaseItem>>('/investigations', signal, { page, size, status }),
    openCase: (resultId: string) => api.post<CaseDetail>('/investigations', { resultId }),
    case: (id: string, signal: AbortSignal) => get<CaseDetail>(`/investigations/${id}`, signal, { includeEvidence: true }),
    patchCase: (id: string, patch: CasePatch) => api.patch<CaseDetail>(`/investigations/${id}`, patch),
    notes: (id: string, page: number, signal: AbortSignal) => get<Page<Note>>(`/investigations/${id}/notes`, signal, { page }),
    addNote: (id: string, expectedVersion: number, body: string) =>
      api.post<{ note: Note; caseVersion: number }>(`/investigations/${id}/notes`, { expectedVersion, body }),
    audit: (id: string, page: number, signal: AbortSignal) => get<Page<Audit>>(`/investigations/${id}/audit`, signal, { page }),
    assignees: (page: number, signal: AbortSignal) => get<Page<Assignee>>('/investigations/assignees', signal, { page }),
    users: (page: number, signal: AbortSignal) => get<Page<User>>('/users', signal, { page }),
    user: (id: string, signal: AbortSignal) => get<User>(`/users/${id}`, signal),
    createUser: (username: string, password: string) => api.post<User>('/users', { username, password }),
    deactivate: (id: string) => api.patch<User>(`/users/${id}`, { active: false }),
    async report(id: string) {
      if (!/^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i.test(id)) throw new ApiError(400, 'INVALID_RUN_ID')
      const { data, headers } = await api.get<Blob>(`/reports/reconciliations/${id}.csv`, { responseType: 'blob', timeout: 45_000 })
      if (!(data instanceof Blob) || !/^text\/csv(?:;|$)/i.test(String(headers['content-type']))) {
        throw new ApiError(undefined, 'INVALID_REPORT')
      }
      return { data, name: `reconciliation-${id.toLowerCase()}.csv` }
    },
  }
}
