import { Eye, EyeOff, LoaderCircle } from 'lucide-react'
import { useId, useState } from 'react'
import type { ComponentProps, ReactNode } from 'react'

interface TextFieldProps extends Omit<ComponentProps<'input'>, 'id'> {
  label: string
  error?: string
  hint?: string
  trailing?: ReactNode
}

export function TextField({ label, error, hint, trailing, ...input }: TextFieldProps) {
  const id = useId()
  return (
    <div className="field">
      <label htmlFor={id}>{label}</label>
      <div className={trailing ? 'input-wrap input-wrap-action' : 'input-wrap'}>
        <input
          {...input}
          id={id}
          className="text-input"
          aria-invalid={error ? true : undefined}
          aria-describedby={error ? `${id}-error` : hint ? `${id}-hint` : undefined}
        />
        {trailing}
      </div>
      {error ? <p className="field-error" id={`${id}-error`} role="alert">{error}</p>
        : hint && <p className="field-hint" id={`${id}-hint`}>{hint}</p>}
    </div>
  )
}

export function PasswordField({ label, ...input }: Omit<TextFieldProps, 'type' | 'trailing'>) {
  const [visible, setVisible] = useState(false)
  return (
    <TextField {...input} label={label} type={visible ? 'text' : 'password'} trailing={
      <button type="button" className="password-toggle" aria-label={`${visible ? 'Hide' : 'Show'} ${label.toLowerCase()}`}
        onClick={() => setVisible(!visible)}>
        {visible ? <EyeOff size={17} aria-hidden /> : <Eye size={17} aria-hidden />}
      </button>
    } />
  )
}

export function SubmitButton({ busy, label, busyLabel }: { busy: boolean; label: string; busyLabel: string }) {
  return (
    <button className="button button-primary" type="submit" disabled={busy} aria-busy={busy}>
      {busy && <LoaderCircle className="loading-icon" size={17} aria-hidden />}
      {busy ? busyLabel : label}
    </button>
  )
}
