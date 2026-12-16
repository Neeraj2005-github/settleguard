import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import type { AxiosAdapter } from 'axios'
import { MemoryRouter } from 'react-router'
import { describe, expect, it, vi } from 'vitest'
import { createApiClient } from '../api/client'
import type { Category } from '../api/workflow'
import { categories } from '../api/workflow'
import { AppRoutes } from '../app/AppRoutes'
import { AuthContext } from '../auth/context'
import { formatMoney } from '../components/Workflow'
import { utcWindowValue } from '../pages/ReconciliationPages'
import { accountId, response } from './httpFixtures'

const runId = '020f928a-9bc9-4018-8888-762206004007'
const caseId = '020f928a-9bc9-4018-8888-762206004008'
const at = '2026-12-14T00:00:00Z'
const internal = { id: 'internal-id', sourceType: 'INTERNAL', originalName: 'internal.csv', fileSize: 128, rowCount: 4, createdAt: at }
const provider = { ...internal, id: 'provider-id', sourceType: 'PROVIDER', originalName: 'provider.csv' }
const counts = Object.fromEntries(Object.keys(categories).map((key) => [key, key === 'MATCHED' ? 0 : 1])) as Record<Category, number>
const run = {
  id: runId, internalBatchId: internal.id, providerBatchId: provider.id, windowStart: at, windowEnd: '2026-12-15T00:00:00Z',
  createdAt: at, completedAt: at, internalRows: 4, providerRows: 4, ruleVersion: 'v1', totalReferences: 4, counts,
}
const duplicate = {
  id: 'result-id', ordinal: 1, reference: 'PAY104', category: 'DUPLICATE_REFERENCE', ruleCode: 'DUPLICATE_EXTERNAL_REFERENCE',
  explanation: 'Two eligible provider rows.', expectedAmount: null, actualAmount: null, amountDelta: null,
  expectedStatus: null, actualStatus: null, mismatches: [], internalCandidates: [{ id: 'internal-row', rowNumber: 5 }],
  providerCandidates: [{ id: 'provider-row-one', rowNumber: 4 }, { id: 'provider-row-two', rowNumber: 5 }],
}

function page<T>(items: T[], number = 0, pages = 1) {
  return { items, page: number, size: 25, totalElements: items.length * pages, totalPages: items.length ? pages : 0 }
}

function open(path: string, adapter: AxiosAdapter, role: 'OPERATOR' | 'ADMIN' = 'OPERATOR') {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })
  const api = createApiClient({ adapter, token: () => 'synthetic-workflow-token', unauthorized: vi.fn() })
  const account = { id: accountId, organizationId: accountId, username: 'operator_demo', role }
  render(<QueryClientProvider client={client}><MemoryRouter initialEntries={[path]}>
    <AuthContext.Provider value={{ account, api, notice: null, logout: vi.fn(), login: vi.fn(), changePassword: vi.fn() }}>
      <AppRoutes />
    </AuthContext.Provider>
  </MemoryRouter></QueryClientProvider>)
  return userEvent.setup()
}

describe('Financial workflows', () => {
  it('preserves large scale-two values, negative amounts and nulls, and interprets the window as UTC', () => {
    expect(formatMoney('12345678901234567.89')).toBe('12,34,56,78,90,12,34,567.89 INR')
    expect(formatMoney('-100.00')).toBe('-100.00 INR')
    expect(formatMoney('0.00')).toBe('0.00 INR')
    expect(formatMoney(null)).toBe('—')
    expect(utcWindowValue('2026-12-14T00:00')).toBe('2026-12-14T00:00:00.000Z')
    expect(utcWindowValue('2026-02-31T00:00')).toBeUndefined()
  })

  it('loads import history and distinguishes a new upload, replay and structured validation errors', async () => {
    let uploads = 0
    const adapter = vi.fn<AxiosAdapter>((config) => {
      if (config.url === '/imports') return response(config, 200, page([internal]))
      if (config.method === 'post') {
        expect(config.data.get('file')).toBeInstanceOf(File)
        uploads++
        if (uploads < 3) return response(config, uploads === 1 ? 201 : 200, internal)
        return response(config, 422, { code: 'INVALID_CSV', errors: [{ code: 'BAD_VALUE', row: 3, field: 'currency', reason: 'Use INR.' }] })
      }
      return response(config, 404)
    })
    const user = open('/imports', adapter)
    expect(await screen.findByRole('link', { name: 'internal.csv' })).toBeVisible()
    await user.upload(screen.getByLabelText('Internal payments CSV'), new File(['synthetic'], 'internal.csv', { type: 'text/csv' }))
    const button = screen.getByRole('button', { name: 'Upload internal CSV' })
    await user.click(button)
    expect(await screen.findByText('CSV imported.', { exact: false })).toBeVisible()
    await user.click(button)
    expect(await screen.findByText('Identical file already imported. Reused batch.', { exact: false })).toBeVisible()
    await user.click(button)
    expect(await screen.findByRole('list', { name: 'CSV validation errors' })).toHaveTextContent('Row 3 · currency · Use INR.')
  })

  it('selects typed batches, rejects reversed windows, and navigates to a replayed run', async () => {
    const adapter = vi.fn<AxiosAdapter>((config) => {
      if (config.url === '/imports') return response(config, 200, page([config.params.sourceType === 'INTERNAL' ? internal : provider]))
      if (config.url === '/reconciliations' && config.method === 'post') return response(config, 200, run)
      if (config.url === `/reconciliations/${runId}`) return response(config, 200, run)
      if (config.url?.endsWith('/results')) return response(config, 200, page([]))
      return response(config, 200, internal)
    })
    const user = open('/reconciliation/new', adapter)
    await user.selectOptions(await screen.findByLabelText('Internal payments batch'), internal.id)
    await user.selectOptions(await screen.findByLabelText('Provider settlements batch'), provider.id)
    fireEvent.change(screen.getByLabelText('Window start (UTC)'), { target: { value: '2026-12-14T00:00' } })
    fireEvent.change(screen.getByLabelText('Window end (UTC)'), { target: { value: '2026-12-13T00:00' } })
    await user.click(screen.getByRole('button', { name: 'Run reconciliation' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('valid UTC end later')
    expect(adapter.mock.calls.some(([config]) => config.method === 'post')).toBe(false)
    fireEvent.change(screen.getByLabelText('Window end (UTC)'), { target: { value: '2026-12-15T00:00' } })
    await user.click(screen.getByRole('button', { name: 'Run reconciliation' }))
    expect(await screen.findByText('Reused the existing completed run.')).toBeVisible()
    expect(await screen.findByRole('heading', { name: 'Run summary' })).toBeVisible()
    const submitted = adapter.mock.calls.find(([config]) => config.method === 'post')?.[0]
    expect(JSON.parse(submitted?.data)).toMatchObject({ internalBatchId: internal.id, providerBatchId: provider.id,
      windowStart: '2026-12-14T00:00:00.000Z', windowEnd: '2026-12-15T00:00:00.000Z' })
  })

  it('filters and pages database results, and shows both persisted duplicate candidates', async () => {
    const adapter = vi.fn<AxiosAdapter>((config) => {
      if (config.url?.endsWith('/results')) return response(config, 200, page([duplicate], config.params.page, 2))
      if (config.url?.startsWith('/imports/')) return response(config, 200, internal)
      return response(config, 200, run)
    })
    const user = open(`/reconciliation/${runId}`, adapter)
    await user.selectOptions(await screen.findByLabelText('Category'), 'DUPLICATE_REFERENCE')
    await user.click(await screen.findByRole('button', { name: 'Next' }))
    await waitFor(() => expect(adapter.mock.calls.some(([config]) => config.url?.endsWith('/results')
      && config.params.category === 'DUPLICATE_REFERENCE' && config.params.page === 1)).toBe(true))
    await user.click(await screen.findByText('PAY104', { exact: true }))
    const candidates = screen.getByRole('region', { name: 'Provider candidates' })
    expect(within(candidates).getByText('provider-row-one')).toBeVisible()
    expect(within(candidates).getByText('provider-row-two')).toBeVisible()
    expect(screen.getByRole('button', { name: 'Open investigation' })).toBeVisible()
  })

  it('keeps a stale note draft and only resubmits after explicit review of the new version', async () => {
    let version = 5
    const detail = { id: caseId, resultId: duplicate.id, status: 'REOPENED', assigneeId: null, resolutionReason: null, createdAt: at, updatedAt: at }
    const sent: { expectedVersion: number; body: string }[] = []
    const adapter: AxiosAdapter = (config) => {
      if (config.method === 'post') {
        sent.push(JSON.parse(config.data))
        if (version === 5) { version = 6; return response(config, 409, { code: 'STALE_VERSION' }) }
        version = 7
        return response(config, 201, { caseVersion: 7, note: { id: 'note-id' } })
      }
      if (config.url?.endsWith('/notes')) return response(config, 200, page(version === 7 ? [{ id: 'note-id', authorId: accountId, body: 'My draft.', createdAt: at }] : []))
      if (config.url?.endsWith('/audit')) return response(config, 200, page([{ id: 'event-id', actorId: accountId,
        action: 'CASE_OPENED', caseVersion: 0, beforeState: null, afterState: { status: 'OPEN' }, createdAt: at }]))
      if (config.url?.endsWith('/assignees')) return response(config, 200, page([]))
      return response(config, 200, { ...detail, version })
    }
    const user = open(`/investigations/${caseId}`, adapter)
    const note = await screen.findByLabelText('Note', { exact: true })
    await user.type(note, 'My draft.')
    await user.click(screen.getByRole('button', { name: 'Add note' }))
    expect(await screen.findByRole('heading', { name: 'Case version conflict' })).toBeVisible()
    expect(screen.getByLabelText('Note', { exact: true })).toHaveValue('My draft.')
    expect(sent).toEqual([{ expectedVersion: 5, body: 'My draft.' }])
    await user.click(await screen.findByRole('button', { name: 'I reviewed version 6' }))
    await user.click(screen.getByRole('button', { name: 'Add note' }))
    expect(await screen.findByText('My draft.')).toBeVisible()
    expect(sent).toEqual([{ expectedVersion: 5, body: 'My draft.' }, { expectedVersion: 6, body: 'My draft.' }])
    expect(screen.getByRole('region', { name: 'Audit events' })).toHaveTextContent('Case opened')
  })

  it('surfaces report errors without triggering a download when the backend denies access', async () => {
    const adapter = vi.fn<AxiosAdapter>((config) => config.url?.startsWith('/reports')
      ? response(config, 403, { code: 'FORBIDDEN' }) : response(config, 200, page([run])))
    const user = open('/reports', adapter)
    await user.click(await screen.findByRole('button', { name: 'Download CSV' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Your account cannot perform this action.')
    const request = adapter.mock.calls.find(([config]) => config.url?.startsWith('/reports'))?.[0]
    expect(request?.responseType).toBe('blob')
    expect(request?.headers.get('Authorization')).toBe('Bearer synthetic-workflow-token')
  })

  it('lists ADMIN accounts and provisions a new operator using the supported fields', async () => {
    const existing = { id: accountId, username: 'demo_admin', role: 'ADMIN', active: true, createdAt: at }
    const adapter = vi.fn<AxiosAdapter>((config) => config.method === 'post'
      ? response(config, 201, { id: 'new-operator-id', username: 'new_operator' }) : response(config, 200, page([existing])))
    const user = open('/users', adapter, 'ADMIN')
    expect(await screen.findByRole('link', { name: 'demo_admin' })).toBeVisible()
    await user.type(screen.getByLabelText('Operator username'), 'new_operator')
    await user.type(screen.getByLabelText('Initial password', { exact: true }), 'synthetic-password')
    await user.click(screen.getByRole('button', { name: 'Create operator' }))
    expect(await screen.findByText('Created operator new_operator.')).toBeVisible()
    const request = adapter.mock.calls.find(([config]) => config.method === 'post')?.[0]
    expect(JSON.parse(request?.data)).toEqual({ username: 'new_operator', password: 'synthetic-password' })
  })

  it('keeps keyboard focus in the deactivation flow and returns it on cancel', async () => {
    const account = { id: accountId, username: 'demo_operator', role: 'OPERATOR', active: true, createdAt: at, updatedAt: at }
    const adapter = vi.fn<AxiosAdapter>((config) => response(config, 200,
      config.method === 'patch' ? { ...account, active: false } : account))
    const user = open(`/users/${accountId}`, adapter, 'ADMIN')
    const trigger = await screen.findByRole('button', { name: 'Deactivate operator' })
    trigger.focus()
    await user.keyboard('{Enter}')
    expect(await screen.findByRole('button', { name: 'Cancel' })).toHaveFocus()
    await user.keyboard('{Enter}')
    expect(await screen.findByRole('button', { name: 'Deactivate operator' })).toHaveFocus()
    await user.keyboard('{Enter}{Tab}{Enter}')
    expect(await screen.findByText('Operator deactivated.')).toBeVisible()
    expect(screen.getByRole('heading', { name: 'demo_operator' })).toHaveFocus()
  })
})
