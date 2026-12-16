import { z } from 'zod'

export type Role = 'ADMIN' | 'OPERATOR'

export interface Account {
  id: string
  username: string
  role: Role
  organizationId: string
}

export const loginSchema = z.object({
  username: z.string().min(1, 'Enter your username.')
    .regex(/^[A-Za-z][A-Za-z0-9._-]{2,63}$/, 'Use 3–64 letters, digits, periods, underscores or hyphens. Start with a letter.'),
  password: z.string().min(1, 'Enter your password.'),
})
export type LoginFields = z.infer<typeof loginSchema>

export const newPasswordRule = z.string().refine((password) => {
  const bytes = new TextEncoder().encode(password).length
  return bytes >= 12 && bytes <= 72 && !/\p{Surrogate}/u.test(password)
}, 'Use 12–72 UTF-8 bytes.')

export const passwordSchema = z.object({
  currentPassword: z.string().min(1, 'Enter your current password.'),
  newPassword: newPasswordRule,
  confirmation: z.string().min(1, 'Confirm your new password.'),
}).refine(({ currentPassword, newPassword }) => newPassword !== currentPassword, {
  path: ['newPassword'], message: 'Choose a password different from your current password.',
}).refine(({ newPassword, confirmation }) => newPassword === confirmation, {
  path: ['confirmation'], message: 'The new passwords do not match.',
})
export type PasswordFields = z.infer<typeof passwordSchema>

export const loginResponse = z.object({
  accessToken: z.string().min(1), tokenType: z.literal('Bearer'), expiresIn: z.number().int().positive().max(900),
})

export const tokenHints = z.object({ exp: z.number().int().positive() })

export const accountProfile = z.object({
  id: z.uuid(), username: z.string(), role: z.enum(['ADMIN', 'OPERATOR']), organizationId: z.uuid(),
})
