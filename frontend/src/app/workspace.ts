import { ChartNoAxesColumnIncreasing, ClipboardList, FileDown, FileInput, LayoutDashboard, Settings, Users } from 'lucide-react'
import type { LucideIcon } from 'lucide-react'
import type { Role } from '../auth/contracts'

interface WorkspacePage {
  path: string
  title: string
  description: string
  icon: LucideIcon
  role?: Role
}

export const workspacePages: WorkspacePage[] = [
  { path: '/overview', title: 'Overview', description: 'Access the settlement operations available to your account.', icon: LayoutDashboard, role: 'OPERATOR' },
  { path: '/imports', title: 'Data imports', description: 'Upload internal payment records and provider statements.', icon: FileInput, role: 'OPERATOR' },
  { path: '/reconciliation', title: 'Reconciliation', description: 'Compare imported batches and inspect the evidence behind each result.', icon: ChartNoAxesColumnIncreasing, role: 'OPERATOR' },
  { path: '/investigations', title: 'Investigations', description: 'Review discrepancy cases, notes and audit history.', icon: ClipboardList, role: 'OPERATOR' },
  { path: '/reports', title: 'Reports', description: 'Download CSV reports for completed reconciliation runs.', icon: FileDown, role: 'OPERATOR' },
  { path: '/users', title: 'User management', description: 'Manage operator access to the demo organization.', icon: Users, role: 'ADMIN' },
  { path: '/account', title: 'Account settings', description: 'Manage your SettleGuard password.', icon: Settings },
]

export function landingPath(role: Role): string {
  return role === 'ADMIN' ? '/users' : '/overview'
}
