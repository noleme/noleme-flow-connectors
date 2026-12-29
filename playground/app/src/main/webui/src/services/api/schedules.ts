import type { ToldSchedule, Wanted } from '@/domain/schedule'
import { request } from '@/services/api/client'

const at = (flow: string) => `/api/flows/${flow}/schedule`

/** Null if the flow only runs when someone asks. */
export const getSchedule = (flow: string) => request<ToldSchedule | null>(at(flow))

/** In place of the one that it has. */
export const setSchedule = (flow: string, wanted: Wanted) => request<ToldSchedule>(at(flow), { method: 'PUT', body: wanted })

/** What it would be. The server refuses what can't be. */
export const checkSchedule = (flow: string, wanted: Wanted) => request<ToldSchedule>(`${at(flow)}/check`, { method: 'POST', body: wanted })

export const removeSchedule = (flow: string) => request<void>(at(flow), { method: 'DELETE' })
