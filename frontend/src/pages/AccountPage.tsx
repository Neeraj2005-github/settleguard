import { zodResolver } from '@hookform/resolvers/zod'
import { useForm } from 'react-hook-form'
import { toApiError } from '../api/client'
import { useAuth } from '../auth/context'
import { passwordSchema } from '../auth/contracts'
import type { PasswordFields } from '../auth/contracts'
import { useFormRequest } from '../auth/useFormRequest'
import { PasswordField, SubmitButton } from '../components/FormControls'
import { Message, PageHeader } from '../components/PageElements'

export function AccountPage() {
  const { changePassword } = useAuth()
  const nextRequest = useFormRequest()
  const { register, handleSubmit, formState: { errors, isSubmitting }, setError, clearErrors, reset } = useForm<PasswordFields>({
    resolver: zodResolver(passwordSchema), defaultValues: { currentPassword: '', newPassword: '', confirmation: '' },
  })

  async function submit(fields: PasswordFields) {
    clearErrors('root')
    const signal = nextRequest()
    try {
      await changePassword(fields, signal)
      reset()
    } catch (failure) {
      if (signal.aborted) return
      const error = toApiError(failure)
      if (error.code === 'CURRENT_PASSWORD_INVALID') {
        setError('currentPassword', { message: 'The current password is incorrect.' }, { shouldFocus: true })
        return
      }
      const message = error.code === 'NETWORK_ERROR' ? 'Could not reach SettleGuard. Check your connection and try again.'
        : error.status === 403 ? 'Your account cannot perform this action.' : 'The password could not be changed. Try again.'
      setError('root', { message })
    }
  }

  return (
    <>
      <PageHeader title="Account settings" description="Manage your SettleGuard password." />
      <section className="surface password-surface" aria-labelledby="password-title">
        <h2 id="password-title">Change password</h2>
        <p className="muted">After saving, sign in again with your new password.</p>
        <form className="auth-form" onSubmit={handleSubmit(submit)} noValidate>
          {errors.root?.message && <Message kind="error">{errors.root.message}</Message>}
          <PasswordField label="Current password" autoComplete="current-password" required
            error={errors.currentPassword?.message} {...register('currentPassword')} />
          <PasswordField label="New password" autoComplete="new-password" required hint="Use 12–72 UTF-8 bytes."
            error={errors.newPassword?.message} {...register('newPassword')} />
          <PasswordField label="Confirm new password" autoComplete="new-password" required
            error={errors.confirmation?.message} {...register('confirmation')} />
          <SubmitButton busy={isSubmitting} label="Change password" busyLabel="Saving password…" />
        </form>
      </section>
    </>
  )
}
