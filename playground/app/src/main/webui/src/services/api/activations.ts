import type { Activation, ActivationDetail, Metrics, News, Outcome, Pace, Progress } from '@/domain/activation'
import type { Page } from '@/domain/page'
import { queryOf, request } from '@/services/api/client'
import type { Sort } from '@/services/tools/filters'

/** Which runs to list: those of a flow, or of all the flows of a workspace. `within` and `lasted` are in seconds. */
export interface RunFilter {
  workspace?: string
  flow?: string
  state?: string
  /** How long ago it was asked for, at most. */
  within?: string
  /** How long it ran, at least. */
  lasted?: string
}

/** The latest first, unless told otherwise. The first page is 1. */
export const listActivations = (of: RunFilter & Partial<Sort>, page: number, size: number) => request<Page<Activation>>(`/api/activations?${queryOf({ ...of, page, size })}`)

/** How many runs of a flow can still be stopped. */
export const countGoing = (flow: string) => request<number>(`/api/flows/${flow}/going`)

export const getActivation = (id: string) => request<ActivationDetail>(`/api/activations/${id}`)

/** Null if nothing is kept of it. */
export const getMeasures = (id: string) => request<{ metrics: Metrics } | null>(`/api/activations/${id}/measures`)

/** @param now cuts one that never ends too. Asked once, it completes what it took */
export const stopActivation = (id: string, now: boolean) => request<Activation>(`/api/activations/${id}/stop?now=${now}`, { method: 'POST' })

/** All those of a flow, the ones that wait too. */
export const stopAll = (flow: string) => request<void>(`/api/flows/${flow}/stop`, { method: 'POST' })

/** Holds a stream back, lets it go on, or ends it with what it gave. */
export const paceStream = (id: string, step: string, pace: Pace) => request<Activation>(`/api/activations/${id}/pace`, { method: 'PUT', body: { step, pace } })

/** Tells everything since the start. The browser comes back by itself after a cut, from where it was. */
export function followActivation(id: string, on: { news: (news: News) => void; progress: (progress: Progress) => void; outcome: (outcome: Outcome) => void; state: (activation: Activation) => void }): EventSource {
  const source = new EventSource(`/api/activations/${id}/news`)
  source.addEventListener('news', event => on.news(JSON.parse(event.data) as News))
  source.addEventListener('progress', event => on.progress(JSON.parse(event.data) as Progress))
  source.addEventListener('outcome', event => on.outcome(JSON.parse(event.data) as Outcome))
  source.addEventListener('state', event => on.state(JSON.parse(event.data) as Activation))
  return source
}
