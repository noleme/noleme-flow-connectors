import { PICTOGRAMS } from '@/domain/pictograms'

export interface Workspace {
  /** It is in the address of its pages, and never changes. */
  id: string
  name: string
  description: string
  /** One or two letters, or the name of a pictogram. Empty for the letters of its name. */
  badge: string
  version: number
  /** Its connections, as a flow has them. */
  yaml: string
  /** How many it has. */
  flows: number
  /** How many it has of its own, without those of the default one. */
  connections: number
  /** Whether whoever signs in can open it, and run its flows. */
  isDemo: boolean
}

/** It always exists, and its connections are for the flows of all workspaces. */
export const DEFAULT_WORKSPACE = 'default'

export const pictogramOf = (badge: string): string | undefined => Object.hasOwn(PICTOGRAMS, badge) ? PICTOGRAMS[badge] : undefined

/** Those of its badge, or else the first ones of its first two words, or of the only one. */
export function lettersOf(name: string, badge: string): string {
  if (badge && [...badge].length <= 2)
    return badge
  const words = name.split(/[^\p{L}\p{N}]+/u).filter(Boolean).map(word => [...word])
  return (words.length > 1 ? [words[0]![0], words[1]![0]] : (words[0] ?? []).slice(0, 2)).join('').toUpperCase()
}
