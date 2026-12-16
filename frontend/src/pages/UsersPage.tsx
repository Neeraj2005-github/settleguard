import { zodResolver } from '@hookform/resolvers/zod'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { useForm } from 'react-hook-form'
import { Link, useParams } from 'react-router'
import { z } from 'zod'
import { keys } from '../api/workflow'
import { loginSchema, newPasswordRule } from '../auth/contracts'
import { PasswordField, SubmitButton, TextField } from '../components/FormControls'
import { Message, PageHeader } from '../components/PageElements'
import { ErrorMessage, Pager, QueryPanel, Table, time, useWorkflow } from '../components/Workflow'

const createAccount = z.object({ username: loginSchema.shape.username, password: newPasswordRule })
type CreateAccount = z.infer<typeof createAccount>

export function UsersPage() {
  const api = useWorkflow()
  const cache = useQueryClient()
  const [page, setPage] = useState(0)
  const [outcome, setOutcome] = useState<{ created?: string; error?: unknown }>({})
  const query = useQuery({ queryKey: [...keys.users, 'list', page], queryFn: ({ signal }) => api.users(page, signal) })
  const { register, handleSubmit, reset, formState: { errors, isSubmitting } } = useForm<CreateAccount>({
    resolver: zodResolver(createAccount), defaultValues: { username: '', password: '' },
  })

  const submit = handleSubmit(async (fields) => {
    // Keep the password out of the mutation cache.
    setOutcome({})
    try {
      const response = await api.createUser(fields.username, fields.password)
      reset()
      cache.setQueryData([...keys.users, 'detail', response.data.id], response.data)
      void cache.invalidateQueries({ queryKey: [...keys.users, 'list'] })
      setOutcome({ created: response.data.username })
    } catch (error) {
      setOutcome({ error })
    }
  })

  return <>
    <PageHeader title="User management" description="Create operator accounts and manage access to the demo organization." />
    <section className="surface work-panel"><h2>Create operator</h2>
      <form className="workflow-form" onSubmit={submit} noValidate>
        <TextField label="Operator username" autoComplete="off" required {...register('username')} error={errors.username?.message} />
        <PasswordField label="Initial password" autoComplete="new-password" hint="Use 12–72 UTF-8 bytes." required {...register('password')} error={errors.password?.message} />
        <ErrorMessage error={outcome.error} />
        {outcome.created && <Message kind="success">Created operator {outcome.created}.</Message>}
        <SubmitButton busy={isSubmitting} label="Create operator" busyLabel="Creating operator…" />
      </form>
    </section>
    <section className="surface work-panel"><h2>Accounts</h2>
      <QueryPanel query={query}>{(data) => <>
        {data.items.length ? <Table label="Accounts" headers={['Username', 'Role', 'Account status', 'Created']}>
          {data.items.map((user) => <tr key={user.id}><td><Link to={`/users/${user.id}`}>{user.username}</Link></td>
            <td>{user.role}</td><td>{user.active ? 'Active' : 'Inactive'}</td><td>{time(user.createdAt)}</td></tr>)}
        </Table> : <p className="muted">No accounts on this page.</p>}
        <Pager data={data} change={setPage} />
      </>}</QueryPanel>
    </section>
  </>
}

export function UserDetailPage() {
  const { id = '' } = useParams()
  const api = useWorkflow()
  const cache = useQueryClient()
  const [confirm, setConfirm] = useState(false)
  const query = useQuery({ queryKey: [...keys.users, 'detail', id], queryFn: ({ signal }) => api.user(id, signal) })
  const deactivate = useMutation({ mutationFn: () => api.deactivate(id) })
  return <>
    <PageHeader title="Account details" description="Review the account and its current access." />
    <Link to="/users">Back to user management</Link>
    <section className="surface work-panel"><QueryPanel query={query}>{(user) => <>
      <h2>{user.username}</h2>
      <dl className="metadata">
        <div><dt>Account ID</dt><dd>{user.id}</dd></div><div><dt>Role</dt><dd>{user.role}</dd></div>
        <div><dt>Status</dt><dd>{user.active ? 'Active' : 'Inactive'}</dd></div>
        <div><dt>Created</dt><dd>{time(user.createdAt)}</dd></div><div><dt>Updated</dt><dd>{time(user.updatedAt)}</dd></div>
      </dl>
      {user.role === 'OPERATOR' && user.active && (confirm ? <div className="actions">
        <p>Deactivate {user.username} and invalidate their current access?</p>
        <button type="button" className="button button-quiet" disabled={deactivate.isPending} onClick={() => setConfirm(false)}>Cancel</button>
        <button type="button" className="button button-primary" disabled={deactivate.isPending} onClick={() => deactivate.mutate(undefined, {
          onSuccess: ({ data }) => {
            cache.setQueryData([...keys.users, 'detail', id], data)
            void cache.invalidateQueries({ queryKey: [...keys.users, 'list'] })
            setConfirm(false)
          },
        })}>{deactivate.isPending ? 'Deactivating…' : 'Confirm deactivation'}</button>
      </div> : <button type="button" className="button button-quiet" onClick={() => setConfirm(true)}>Deactivate operator</button>)}
      <ErrorMessage error={deactivate.error} />
      {deactivate.isSuccess && <Message kind="success">Operator deactivated.</Message>}
    </>}</QueryPanel></section>
  </>
}
