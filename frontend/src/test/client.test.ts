import { AxiosError, AxiosHeaders } from 'axios'
import type { AxiosAdapter } from 'axios'
import { describe, expect, it, vi } from 'vitest'
import { ApiError, createApiClient, toApiError } from '../api/client'
import { response } from './httpFixtures'

describe('API client', () => {
  it('adds Authorization to protected requests and keeps login requests credential-free', async () => {
    const adapter = vi.fn<AxiosAdapter>((config) => response(config, 200))
    const api = createApiClient({ token: () => 'synthetic-token', unauthorized: vi.fn(), adapter })
    await api.get('/users')
    await api.post('/auth/login', {}, { headers: { Authorization: 'Bearer override' } })
    expect(adapter.mock.calls[0]?.[0].headers.get('Authorization')).toBe('Bearer synthetic-token')
    expect(adapter.mock.calls[1]?.[0].headers.has('Authorization')).toBe(false)
  })

  it('blocks absolute URLs before they can receive a bearer header', async () => {
    const adapter = vi.fn()
    const api = createApiClient({ token: () => 'synthetic-token', unauthorized: vi.fn(), adapter })
    await expect(api.get('https://example.invalid')).rejects.toMatchObject({ code: 'INVALID_API_PATH' })
    await expect(api.get('//example.invalid')).rejects.toMatchObject({ code: 'INVALID_API_PATH' })
    expect(adapter).not.toHaveBeenCalled()
  })

  it('parses Problem Details and Retry-After without retaining request data or raw detail', async () => {
    const error = new AxiosError('Raw error', undefined, undefined, undefined, {
      config: { headers: new AxiosHeaders() }, status: 429, statusText: '',
      data: { code: 'LOGIN_THROTTLED', status: 429, detail: 'raw response' },
      headers: new AxiosHeaders({ 'retry-after': '60' }),
    })
    const parsed = toApiError(error)
    expect(parsed).toBeInstanceOf(ApiError)
    expect(parsed).toMatchObject({ status: 429, code: 'LOGIN_THROTTLED', retryAfter: 60 })
    expect(parsed).not.toHaveProperty('config')
    expect(parsed.message).not.toContain('raw')
  })

  it('invalidates only the token attached to a protected 401', async () => {
    const unauthorized = vi.fn()
    const api = createApiClient({ token: () => 'old-token', unauthorized,
      adapter: (config) => response(config, 401, { code: 'UNAUTHENTICATED' }) })
    await expect(api.get('/users')).rejects.toMatchObject({ status: 401 })
    await expect(api.post('/auth/login', {})).rejects.toMatchObject({ status: 401 })
    expect(unauthorized).toHaveBeenCalledExactlyOnceWith('old-token')
  })

  it('keeps the session on HTTP 403 and normalizes network failures', async () => {
    const unauthorized = vi.fn()
    const api = createApiClient({ token: () => 'synthetic-token', unauthorized,
      adapter: (config) => config.url === '/users' ? response(config, 403, { code: 'FORBIDDEN' })
        : Promise.reject(new AxiosError('Offline', 'ERR_NETWORK', config)) })
    await expect(api.get('/users')).rejects.toMatchObject({ status: 403, code: 'FORBIDDEN' })
    await expect(api.get('/reconciliations/fixture')).rejects.toMatchObject({ code: 'NETWORK_ERROR' })
    expect(unauthorized).not.toHaveBeenCalled()
  })
})
