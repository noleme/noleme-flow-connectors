export type Unit = 'SECONDS' | 'MINUTES' | 'HOURS' | 'DAYS' | 'WEEKS'

/** When a flow runs by itself: at turns, or all the time. */
export type When =
  | { kind: 'every'; many: number; unit: Unit }
  /** The five fields of a crontab. */
  | { kind: 'cron'; expression: string; zone: string }
  | { kind: 'always' }

export interface Wanted {
  when: When
  /** For each run, as someone types them. `${today}` and `${yesterday}` are told by the turn. */
  inputs: Record<string, string>
  isOn: boolean
}

export interface Schedule extends Wanted {
  flow: string
  /** When it was set as it is. */
  since: string
  /** How many turns came while the flow was still running. */
  skipped: number
  /** Its next turn. None if it's off, or always active. */
  next: string | null
}

export interface ToldSchedule {
  schedule: Schedule
  /** The times that it starts, as far as anyone can tell. */
  next: string[]
}

export const UNITS: Unit[] = ['SECONDS', 'MINUTES', 'HOURS', 'DAYS', 'WEEKS']

/** In a few words, such as `every 10 minutes`. */
export function whenText(when: When): string {
  switch (when.kind) {
    case 'every': {
      const unit = when.unit.toLowerCase()
      return when.many === 1 ? `every ${unit.slice(0, -1)}` : `every ${when.many} ${unit}`
    }
    case 'cron': return when.expression
    case 'always': return 'always active'
  }
}
