import { keep, readKept } from '@/services/tools/kept'
import { me } from '@/services/tools/me'

/** What was typed and not saved, with the version it was made from. The browser keeps it, for a page that is left. Others may sign in there: each has their own. */
export interface Draft {
  version: number
  yaml: string
}

const key = (flow: string) => ['playground.draft', me.value.id, flow].filter(Boolean).join('.')

export function readDraft(flow: string): Draft | null {
  try {
    return JSON.parse(readKept(key(flow)) ?? 'null') as Draft | null
  }
  catch {
    return null
  }
}

export const writeDraft = (flow: string, draft: Draft | null): void => keep(key(flow), draft && JSON.stringify(draft))
