import { AxiosError, AxiosHeaders } from 'axios'
import type { AxiosResponse, InternalAxiosRequestConfig } from 'axios'

export const accountId = '020f928a-9bc9-4018-8888-762206004002'

export function response(config: InternalAxiosRequestConfig, status: number, data?: unknown, headers = {}) {
  const result: AxiosResponse<unknown> = { config, status, statusText: '', data, headers: new AxiosHeaders(headers) }
  return status >= 400 ? Promise.reject(new AxiosError('Synthetic response', undefined, config, undefined, result))
    : Promise.resolve(result)
}

export function testToken(exp = Math.floor(Date.now() / 1000) + 900) {
  return `test.${btoa(JSON.stringify({ sub: accountId, exp })).replace(/=/g, '')}.mock`
}
