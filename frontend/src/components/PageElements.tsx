import { CircleAlert, CircleCheck } from 'lucide-react'
import type { ReactNode } from 'react'

export function Brand() {
  return (
    <span className="brand">
      <span className="brand-symbol">
        <svg width="22" height="22" viewBox="0 0 24 24" fill="none" aria-hidden="true">
          <path d="M12 2.8 20 6v5.2c0 4.5-3.5 7.7-8 10-4.5-2.3-8-5.5-8-10V6l8-3.2Z" stroke="currentColor" strokeWidth="1.65" strokeLinejoin="round" />
          <path d="m8.6 12 2.2 2.2 4.8-5.1" stroke="currentColor" strokeWidth="1.65" strokeLinecap="round" strokeLinejoin="round" />
        </svg>
      </span>
      <span>SettleGuard</span>
    </span>
  )
}

export function Message({ kind, children }: { kind: 'error' | 'success' | 'info'; children: ReactNode }) {
  const Icon = kind === 'success' ? CircleCheck : CircleAlert
  return (
    <div role={kind === 'error' ? 'alert' : 'status'} className={`message message-${kind}`}>
      <Icon size={18} aria-hidden /> <span>{children}</span>
    </div>
  )
}

export function PageHeader({ title, description }: { title: string; description: string }) {
  return (
    <header className="page-heading">
      <h1>{title}</h1>
      <p>{description}</p>
    </header>
  )
}
