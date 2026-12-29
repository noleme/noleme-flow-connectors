import type { Activation, FlowMetrics } from '@/domain/activation'
import type { Checked, FlowSummary, Inside, JavaText, Module, Place, SavedFlow, Variable, Version } from '@/domain/flow'
import type { Page } from '@/domain/page'
import { queryOf, request } from '@/services/api/client'
import type { Sort } from '@/services/tools/filters'

const within = (url: string, workspace: string) => `${url}?workspace=${encodeURIComponent(workspace)}`

/** By their names, unless told otherwise. The first page is 1. A filter that is empty lets all of them through. */
export const listFlows = (workspace: string, filters: { name?: string; trigger?: string } & Partial<Sort>, page: number, size: number) => request<Page<FlowSummary>>(`/api/flows?${queryOf({ workspace, ...filters, page, size })}`)

/** The one that others use as `flows.NAME`. */
export const getFlowNamed = (name: string) => request<SavedFlow>(`/api/flows/named/${encodeURIComponent(name)}`)

export const getFlow = (id: string) => request<SavedFlow>(`/api/flows/${id}`)

/** One without a name yet: it can be changed and run, and its first save names it. */
export const openFlow = (workspace: string, title: string, yaml: string) => request<SavedFlow>(within('/api/flows', workspace), { method: 'POST', body: { title, yaml } })

/** `version` is the one that was edited: the server refuses if there is a newer one. */
export const saveFlow = (id: string, version: number, yaml: string) => request<SavedFlow>(`/api/flows/${id}`, { method: 'PUT', body: { version, yaml } })

/** The first save. */
export const nameFlow = (id: string, name: string, yaml: string) => request<SavedFlow>(`/api/flows/${id}`, { method: 'PUT', body: { version: 0, name, yaml } })

/** Its name stays: other flows use it by that. */
export const renameFlow = (id: string, title: string) => request<void>(`/api/flows/${id}/title`, { method: 'PUT', body: { title } })

export const moveFlow = (id: string, workspace: string) => request<void>(`/api/flows/${id}/workspace`, { method: 'PUT', body: { workspace } })

/** The last call wins: a step that is moved isn't a new version. */
export const arrangeFlow = (id: string, layout: Record<string, Place>) => request<void>(`/api/flows/${id}/layout`, { method: 'PUT', body: layout })

export const listVersions = (id: string) => request<Version[]>(`/api/flows/${id}/versions`)

export const getVersion = (id: string, version: number) => request<{ yaml: string }>(`/api/flows/${id}/versions/${version}`)

export const deleteFlow = (id: string) => request<void>(`/api/flows/${id}`, { method: 'DELETE' })

export const runFlow = (id: string, yaml: string, inputs: Record<string, string>) => request<Activation>(`/api/flows/${id}/activations`, { method: 'POST', body: { yaml, inputs } })

export const getMetrics = (id: string) => request<FlowMetrics>(`/api/flows/${id}/metrics`)

/** As a flow of that workspace. */
export const checkText = (workspace: string, yaml: string) => request<Checked>(within('/api/check', workspace), { method: 'POST', body: { yaml } })

/** As a class. Without it, the problems tell what can't be written. */
export const writeJava = (workspace: string, flow: string, name: string, yaml: string) => request<JavaText>(within('/api/java', workspace), { method: 'POST', body: { flow, name, yaml } })

export const openStep = (workspace: string, yaml: string, step: string) => request<Inside>(within('/api/inside', workspace), { method: 'POST', body: { yaml, step } })

/** With the flows that those of the workspace can use. */
export const listModules = (workspace: string) => request<Module[]>(within('/api/modules', workspace))

export const listVariables = () => request<Variable[]>('/api/variables')
