import type { Activation } from '@/domain/activation'

const dates = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'medium' })

export const dateText = (instant: string): string => dates.format(new Date(instant))

export function durationText(millis: number): string {
  /* A step can take less than a millisecond, and a tick can be anywhere */
  if (millis > 0 && millis < 10)
    return `${Number(millis.toPrecision(2))} ms`
  if (millis < 1_000)
    return `${Math.round(millis)} ms`
  if (millis < 60_000)
    return `${(millis / 1_000).toFixed(1)} s`
  const seconds = Math.round(millis / 1_000)
  return `${Math.floor(seconds / 60)} min ${seconds % 60} s`
}

/** Null if it hasn't started, or if nothing tells when it ended. */
export function lasted(activation: Activation, now: number): string | null {
  if (!activation.startedAt || activation.state === 'LOST')
    return null
  return durationText(Math.max(0, (activation.endedAt ? Date.parse(activation.endedAt) : now) - Date.parse(activation.startedAt)))
}
