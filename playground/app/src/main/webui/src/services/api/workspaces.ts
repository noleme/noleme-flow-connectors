import type { Reachable } from '@/domain/flow'
import type { Workspace } from '@/domain/workspace'
import { request } from '@/services/api/client'

/** The default one first. */
export const listWorkspaces = () => request<Workspace[]>('/api/workspaces')

export const getWorkspace = (id: string) => request<Workspace>(`/api/workspaces/${encodeURIComponent(id)}`)

export const createWorkspace = (name: string, description: string) => request<Workspace>('/api/workspaces', { method: 'POST', body: { name, description } })

/** `version` is the one that was edited: the server refuses if there is a newer one. */
export const saveWorkspace = ({ id, version, name, description, badge, yaml }: Workspace) => request<Workspace>(`/api/workspaces/${encodeURIComponent(id)}`, { method: 'PUT', body: { version, name, description, badge, yaml } })

export const deleteWorkspace = (id: string) => request<void>(`/api/workspaces/${encodeURIComponent(id)}`, { method: 'DELETE' })

/** The connections that its flows would share with that text. */
export const checkWorkspace = (id: string, yaml: string) => request<Reachable[]>(`/api/workspaces/${encodeURIComponent(id)}/check`, { method: 'POST', body: { yaml } })
