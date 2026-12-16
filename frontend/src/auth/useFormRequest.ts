import { useEffect, useRef } from 'react'

export function useFormRequest() {
  const request = useRef<AbortController | null>(null)
  useEffect(() => () => request.current?.abort(), [])

  return () => {
    request.current?.abort()
    request.current = new AbortController()
    return request.current.signal
  }
}
