import type { Timing } from '@/domain/activation'

/** A step, with where its bar is, in percents of the width. */
export interface TimelineRow extends Timing {
  step: string
  left: number
  width: number
}

export interface Timeline {
  /** The first to start is the first. */
  rows: TimelineRow[]
  ticks: { at: number; left: number }[]
}

const MOST_TICKS = 6

export function timelineOf(timings: Record<string, Timing>): Timeline {
  const all = Object.entries(timings)
  const end = Math.max(...all.map(([, timing]) => timing.to), 0) || 1
  const every = tickOf(end)
  return {
    rows: all
      .map(([step, timing]) => ({ step, ...timing, left: 100 * timing.from / end, width: 100 * (timing.to - timing.from) / end }))
      .sort((a, b) => a.from - b.from || a.step.localeCompare(b.step)),
    ticks: Array.from({ length: Math.floor(end / every) + 1 }, (_, index) => ({ at: index * every, left: 100 * index * every / end })),
  }
}

/** 1, 2 or 5, or ten times that, and so on. */
function tickOf(end: number): number {
  const power = 10 ** Math.floor(Math.log10(end / MOST_TICKS))
  return power * [1, 2, 5, 10].find(one => end / (one * power) <= MOST_TICKS)!
}
