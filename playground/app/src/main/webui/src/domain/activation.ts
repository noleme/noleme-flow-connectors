import type { Problem } from '@/domain/flow'

export type State = 'QUEUED' | 'RUNNING' | 'SUCCEEDED' | 'FAILED' | 'STOPPED' | 'LOST'

/** One time that a flow was asked to run. */
export interface Activation {
  id: string
  flow: string
  flowTitle: string
  /** The defaults are there too. */
  inputs: Record<string, string>
  /** Someone, a turn of its schedule, or a schedule that keeps it always active. */
  origin: 'MANUAL' | 'SCHEDULED' | 'ALWAYS' | 'CALL'
  state: State
  askedAt: string
  startedAt: string | null
  stopAskedAt: string | null
  endedAt: string | null
}

/** What a run does once someone asked it to stop. One that never ends takes its time. */
export const STOPS = 'It is stopping, and completes what it already took. Stop now cuts that short'

export interface ActivationDetail {
  activation: Activation
  yaml: string
  outcome: Outcome | null
}

export interface Outcome {
  problems: Problem[]
  results: Record<string, Kept>
  samples: Record<string, Kept>
  /** By step: what it failed for without stopping the run. */
  failures: Record<string, Kept>
}

/** `seen` may be more than what `value` has: the latest ones for a sample or a failure. */
export interface Kept {
  /** The one that kept it, as in `orders/seen` for one of a flow that is a step. */
  step: string
  seen: number
  value: unknown
  /** Whether `value` is a chart, or a list of them. */
  charts?: boolean
  /** Whether `value` was too large, and lacks the end of its texts or of its lists. */
  cut?: boolean
}

/** `at` is in milliseconds since the start. */
export interface LogLine {
  at: number
  level: string
  step: string
  text: string
}

/** How many values each output of each step gave. */
export type Given = Record<string, Record<string, number>>

/** When a step worked, in milliseconds since the start of the run. Several values at once make `busy` longer than it lasted. */
export interface Timing {
  from: number
  to: number
  busy: number
  slowest: number
}

export interface News {
  lines: LogLine[]
}

/** What someone wants of a stream while it runs. One that stops ends with what it gave. */
export type Pace = 'GO_ON' | 'WAIT' | 'STOP'

/** How far a run is. */
export interface Progress {
  given: Given
  /** By step. */
  timings: Record<string, Timing>
  /** Of each stream that can be held back, by step. */
  paces: Record<string, Pace>
}

/** In milliseconds. */
export interface Spread {
  count: number
  total: number
  mean: number
  p95: number
  max: number
}

/** Of a run, or of several together. */
export interface Metrics {
  /** `none` is the error of those that succeeded. */
  runs: { error: string; took: Spread }[]
  waits: Spread | null
  steps: { step: string; node: string; outcome: string; took: Spread }[]
  missed: { step: string; node: string; reason: string; count: number }[]
}

/** The latest runs of a flow together. `since` is when the first of them started. */
export interface FlowMetrics {
  activations: number
  since: string | null
  metrics: Metrics
}

export const isOver = (state: State): boolean => state !== 'QUEUED' && state !== 'RUNNING'

export const STATE_NAMES: Record<State, string> = {
  QUEUED: 'Waiting',
  RUNNING: 'Running',
  SUCCEEDED: 'Succeeded',
  FAILED: 'Failed',
  STOPPED: 'Stopped',
  LOST: 'Lost',
}
