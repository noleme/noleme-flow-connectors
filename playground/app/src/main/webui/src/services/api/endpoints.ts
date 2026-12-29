import type { ToldEndpoint, WantedEndpoint } from '@/domain/endpoint'
import { request } from '@/services/api/client'

const at = (flow: string) => `/api/flows/${flow}/endpoint`

/** Null if programs can't call the flow. */
export const getEndpoint = (flow: string) => request<ToldEndpoint | null>(at(flow))

/** In place of the one that it has. */
export const setEndpoint = (flow: string, wanted: WantedEndpoint) => request<ToldEndpoint>(at(flow), { method: 'PUT', body: wanted })

/** What it would be. The server refuses what no call could use. */
export const checkEndpoint = (flow: string, wanted: WantedEndpoint) => request<ToldEndpoint>(`${at(flow)}/check`, { method: 'POST', body: wanted })

export const removeEndpoint = (flow: string) => request<void>(at(flow), { method: 'DELETE' })
