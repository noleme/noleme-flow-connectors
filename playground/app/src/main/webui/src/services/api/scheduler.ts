import { request } from '@/services/api/client'

/** How many runs can go on at once, how many do, and how many wait for their turn. */
export interface Places {
  most: number
  running: number
  waiting: number
}

/** Of the runs that someone starts, and of those of the schedules. */
export interface RunPlaces {
  manual: Places
  scheduled: Places
}

export const getPlaces = () => request<RunPlaces>('/api/scheduler')

/** For the next starts of the server too. */
export const setPlaces = (manual: number, scheduled: number) => request<RunPlaces>('/api/scheduler', { method: 'PUT', body: { manual, scheduled } })
