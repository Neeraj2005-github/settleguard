import axios from 'axios'
import type { AxiosAdapter } from 'axios'

export const apiBaseUrl = import.meta.env.VITE_API_BASE_URL || 'http://127.0.0.1:8080/api/v1'

export class ApiError extends Error {
  constructor(
    readonly status: number | undefined,
    readonly code: string,
    readonly retryAfter?: number,
    readonly issues: ValidationIssue[] = [],
  ) {
    super(code)
    this.name = 'ApiError'
  }
}

interface ValidationIssue {
  code: string
  row?: number
  field?: string
  reason: string
}

function issues(data: unknown): ValidationIssue[] {
  if (typeof data !== 'object' || !data || !('errors' in data) || !Array.isArray(data.errors)) return []
  return data.errors.slice(0, 20).flatMap((issue: unknown) => {
    if (typeof issue !== 'object' || !issue || !('code' in issue) || typeof issue.code !== 'string'
      || !('reason' in issue) || typeof issue.reason !== 'string') return []
    return [{ code: issue.code, reason: issue.reason,
      row: 'row' in issue && typeof issue.row === 'number' ? issue.row : undefined,
      field: 'field' in issue && typeof issue.field === 'string' ? issue.field : undefined }]
  })
}

export function toApiError(error: unknown): ApiError {
  if (error instanceof ApiError) return error
  if (!axios.isAxiosError<unknown>(error)) return new ApiError(undefined, 'UNEXPECTED')
  if (axios.isCancel(error)) return new ApiError(undefined, 'CANCELED')

  const response = error.response
  if (!response) return new ApiError(undefined, error.code === 'ECONNABORTED' || error.code === 'ETIMEDOUT' ? 'TIMEOUT' : 'NETWORK_ERROR')
  const data = response.data
  const code = typeof data === 'object' && data !== null && 'code' in data
    && typeof data.code === 'string' && /^[A-Z][A-Z0-9_]{0,63}$/.test(data.code)
    ? data.code : 'REQUEST_FAILED'
  const retryHeader: unknown = response.headers['retry-after']
  const retryAfter = typeof retryHeader === 'string' && /^\d{1,6}$/.test(retryHeader)
    ? Number(retryHeader) : undefined
  return new ApiError(response.status, code, retryAfter, issues(data))
}

interface ClientOptions {
  token: () => string | undefined
  unauthorized: (token: string) => void
  adapter?: AxiosAdapter
  scope?: AbortSignal
}

export function createApiClient({ token, unauthorized, adapter, scope }: ClientOptions) {
  const api = axios.create({
    baseURL: apiBaseUrl,
    timeout: 10_000,
    withCredentials: false,
    adapter,
  })

  api.interceptors.request.use((request) => {
    if (scope?.aborted) throw new ApiError(undefined, 'CANCELED')
    if (scope) request.signal = request.signal instanceof AbortSignal ? AbortSignal.any([scope, request.signal]) : scope
    // Keep credential-bearing calls on the configured API and reject caller-supplied origins.
    if (!request.url?.startsWith('/') || /^\/[\\/]/.test(request.url) || request.baseURL !== apiBaseUrl) {
      throw new ApiError(undefined, 'INVALID_API_PATH')
    }
    if (request.url === '/auth/login') {
      request.headers.delete('Authorization')
    } else if (!request.headers.has('Authorization')) {
      const accessToken = token()
      if (accessToken) request.headers.set('Authorization', `Bearer ${accessToken}`)
    }
    return request
  })

  api.interceptors.response.use((response) => {
    if (scope?.aborted) throw new ApiError(undefined, 'CANCELED')
    return response
  }, async (error: unknown) => {
    if (scope?.aborted) throw new ApiError(undefined, 'CANCELED')
    if (axios.isAxiosError<unknown>(error) && error.response?.data instanceof Blob) {
      const blob = error.response.data
      if (blob.type.includes('json') && blob.size < 65_536) {
        try { error.response.data = JSON.parse(await blob.text()) as unknown } catch { /* Fall back to status. */ }
      }
    }
    const failure = toApiError(error)
    if (failure.status === 401 && axios.isAxiosError(error)) {
      const authorization = error.config?.headers.get('Authorization')
      if (typeof authorization === 'string' && authorization.startsWith('Bearer ')) {
        unauthorized(authorization.slice(7))
      }
    }
    throw failure
  })

  return api
}
