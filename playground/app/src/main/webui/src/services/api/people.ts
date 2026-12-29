import type { ApiKey, Me, Member, Preferences, Role, User } from '@/domain/person'
import { queryOf, request } from '@/services/api/client'

export const getMe = () => request<Me>('/api/me')

export const savePreferences = (preferences: Preferences) => request<void>('/api/me/preferences', { method: 'PUT', body: preferences })

const of = (workspace: string) => `/api/workspaces/${encodeURIComponent(workspace)}`

export const listMembers = (workspace: string) => request<Member[]>(`${of(workspace)}/members`)

/** Those who signed in at least once, members or not. `like` is a part of their name or email. */
export const findPeople = (workspace: string, like: string) => request<Member[]>(`${of(workspace)}/people?${queryOf({ like })}`)

export const setMember = (workspace: string, person: string, role: Role) => request<void>(`${of(workspace)}/members/${person}`, { method: 'PUT', body: { role } })

export const removeMember = (workspace: string, person: string) => request<void>(`${of(workspace)}/members/${person}`, { method: 'DELETE' })

/** Everyone who signed in. */
export const listUsers = () => request<User[]>('/api/users')

/** In the playground itself. Without a role, takes back the one that they were given. */
export const giveRole = (person: string, role: Role | null) => request<void>(`/api/users/${person}/role`, role ? { method: 'PUT', body: { role } } : { method: 'DELETE' })

/** Those of whoever asks, or of everyone for an admin, and for how many days a new one can work at most. */
export const listKeys = (isAll: boolean) => request<{ keys: ApiKey[]; longest: number }>(`/api/keys?${queryOf({ all: String(isAll) })}`)

/** The only answer that has the text of the key. */
export const makeKey = (name: string, role: Role, workspace: string | null, days: number) => request<{ key: ApiKey; text: string }>('/api/keys', { method: 'POST', body: { name, role, workspace, days } })

export const removeKey = (id: string) => request<void>(`/api/keys/${id}`, { method: 'DELETE' })
