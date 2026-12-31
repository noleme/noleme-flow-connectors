import { PICTOGRAMS } from '@/domain/pictograms'

export interface Workspace {
  /** It is in the address of its pages, and never changes. */
  id: string
  name: string
  description: string
  /** One or two letters, or the name of a pictogram. Empty for the letters of its name. Then its color, if it has one, as in `truck:teal`. */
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

/** Those that a badge can have, by the name that is saved. White can be read over each, whatever the theme. */
export const BADGE_COLORS: Record<string, string> = {
  blue: '#2370cd', teal: '#0b7f88', green: '#178921', ochre: '#9d6300', orange: '#b94a01', red: '#c92d33', pink: '#b63f75', violet: '#6d54e0',
}

/** What a badge tells, without its color, and the name of that color. Each is empty if it has none. */
export function partsOf(badge: string): { told: string; color: string } {
  const [told = '', color = ''] = badge.split(':')
  return { told, color }
}

export const colorOf = (badge: string): string | undefined => {
  const { color } = partsOf(badge)
  return Object.hasOwn(BADGE_COLORS, color) ? BADGE_COLORS[color] : undefined
}

export const pictogramOf = (badge: string): string | undefined => {
  const { told } = partsOf(badge)
  return Object.hasOwn(PICTOGRAMS, told) ? PICTOGRAMS[told] : undefined
}

/** Those of its badge, or else the first ones of its first two words, or of the only one. */
export function lettersOf(name: string, badge: string): string {
  const { told } = partsOf(badge)
  if (told && [...told].length <= 2)
    return told
  const words = name.split(/[^\p{L}\p{N}]+/u).filter(Boolean).map(word => [...word])
  return (words.length > 1 ? [words[0]![0], words[1]![0]] : (words[0] ?? []).slice(0, 2)).join('').toUpperCase()
}
