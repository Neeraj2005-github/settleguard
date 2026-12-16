import { zodResolver } from '@hookform/resolvers/zod'
import { LockKeyhole } from 'lucide-react'
import { useForm } from 'react-hook-form'
import { toApiError } from '../api/client'
import { useAuth } from '../auth/context'
import { loginSchema } from '../auth/contracts'
import type { LoginFields } from '../auth/contracts'
import { useFormRequest } from '../auth/useFormRequest'
import { PasswordField, SubmitButton, TextField } from '../components/FormControls'
import { Brand, Message } from '../components/PageElements'

export function LoginPage() {
  const { login, notice } = useAuth()
  const nextRequest = useFormRequest()
  const { register, handleSubmit, formState: { errors, isSubmitting }, setError, clearErrors, reset } = useForm<LoginFields>({
    resolver: zodResolver(loginSchema), defaultValues: { username: '', password: '' },
  })

  async function submit(fields: LoginFields) {
    clearErrors('root')
    const signal = nextRequest()
    try {
      await login(fields, signal)
      reset()
    } catch (failure) {
      if (signal.aborted) return
      const error = toApiError(failure)
      let message = 'Sign-in could not be completed. Try again.'
      if (error.code === 'NETWORK_ERROR') message = 'Could not reach SettleGuard. Check your connection and try again.'
      else if (error.status === 429) {
        message = error.retryAfter === undefined ? 'Too many sign-in attempts. Try again shortly.'
          : `Too many sign-in attempts. Try again in ${error.retryAfter} seconds.`
      } else if (error.status === 401) message = 'The username or password is incorrect.'
      setError('root', { message })
    }
  }

  return (
    <main className="login-layout">
      <div className="login-brand-panel">
        <Brand />
        <div className="login-purpose">
          <h2>Settlement operations</h2>
          <p>Reconcile payment records and investigate discrepancies with traceable evidence.</p>
        </div>
      </div>
      <section className="login-content" aria-labelledby="login-title">
        <div className="login-form-card">
          <div className="form-icon"><LockKeyhole size={23} aria-hidden /></div>
          <h1 id="login-title">Sign in to SettleGuard</h1>
          <p className="login-instruction">Use the account provided by your administrator.</p>
          {notice === 'expired' && <Message kind="info">Your session ended. Sign in to continue.</Message>}
          {notice === 'password-changed' && <Message kind="success">Password changed. Sign in with your new password.</Message>}
          <form onSubmit={handleSubmit(submit)} noValidate className="auth-form">
            {errors.root?.message && <Message kind="error">{errors.root.message}</Message>}
            <TextField label="Username" autoComplete="username" autoCapitalize="none" spellCheck={false}
              required error={errors.username?.message} {...register('username')} />
            <PasswordField label="Password" autoComplete="current-password" required
              error={errors.password?.message} {...register('password')} />
            <SubmitButton busy={isSubmitting} label="Sign in" busyLabel="Signing in…" />
          </form>
        </div>
      </section>
    </main>
  )
}
