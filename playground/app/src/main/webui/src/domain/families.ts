/** The kinds of steps that have the same colour. */
export type Family = 'input' | 'output' | 'data' | 'open' | 'stream' | 'join' | 'slice' | 'function'

/* The path of each icon is that of an SVG, in a square of 24 by 24 */
const KINDS: Record<string, { family: Family; does: string; icon: string }> = {
  input: { family: 'input', does: 'asks for a value when the flow runs', icon: 'M3 7h18v10H3zM7 10v4' },
  from: { family: 'input', does: 'gives a value', icon: 'M9 12a3 3 0 1 1-6 0 3 3 0 0 1 6 0zM9 12h12M16 7l5 5-5 5' },
  sink: { family: 'output', does: 'takes a value, and gives nothing', icon: 'M3 12h13M11 7l5 5-5 5M21 5v14' },
  collect: { family: 'data', does: 'keeps a value as a result', icon: 'M12 3v11M7.5 9.5 12 14l4.5-4.5M4 14v6h16v-6' },
  sample: { family: 'data', does: 'keeps some values to look at', icon: 'M2 12s3.6-6.5 10-6.5S22 12 22 12s-3.6 6.5-10 6.5S2 12 2 12zM12 9.5a2.5 2.5 0 1 1 0 5 2.5 2.5 0 0 1 0-5z' },
  open: { family: 'open', does: 'opens a resource, and closes it once nothing uses it', icon: 'M3 19V5h6l2 3h8v3M3 19l3-8h16l-3 8z' },
  stream: { family: 'stream', does: 'starts a stream: gives many values', icon: 'M3 12h18M9 12l5-7h7M9 12l5 7h7' },
  accumulate: { family: 'stream', does: 'ends a stream: gives one value', icon: 'M3 12h18M15 12l-5-7H3M15 12l-5 7H3' },
  join: { family: 'join', does: 'combines two values', icon: 'M3 5h4l5 7h9M3 19h4l5-7' },
  or: { family: 'join', does: 'gives the first value that was not stopped', icon: 'M3 5h4l5 7h9M3 19h2M7.5 18.3l1.2-1.7M10.5 14.1l1.5-2.1' },
  'wait-for': { family: 'join', does: 'waits for another step', icon: 'M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0zM12 7v5l3 2' },
  slice: { family: 'slice', does: 'is made of several nodes', icon: 'M12 3l9 5-9 5-9-5zM3 12l9 5 9-5M3 16l9 5 9-5' },
  pipe: { family: 'function', does: 'turns a value into another', icon: 'M8 7h8v10H8zM2 12h6M16 12h6' },
}
const OTHER = KINDS.pipe!

export const FAMILY_NAMES: Record<Family, string> = {
  input: 'input',
  output: 'output',
  data: 'data sampling',
  open: 'open: opens a resource',
  stream: 'stream: start/end point',
  join: 'join',
  slice: 'slice: reusable graph',
  function: 'function',
}

export const kindOf = (kind: string | undefined) => KINDS[kind ?? ''] ?? OTHER
export const familyOf = (kind: string | undefined): Family => kindOf(kind).family
/** Its place among the kinds, where those of a family follow each other. */
export const rankOf = (kind: string | undefined): number => Object.values(KINDS).indexOf(kindOf(kind))

/** What there is of each family, in the order of the families, then of the kinds. */
export function byFamily<T extends { kind: string }>(all: T[]): { family: Family; all: T[] }[] {
  const sorted = all.toSorted((one, other) => rankOf(one.kind) - rankOf(other.kind))
  return (Object.keys(FAMILY_NAMES) as Family[]).map(family => ({ family, all: sorted.filter(one => familyOf(one.kind) === family) })).filter(({ all }) => all.length)
}
/** The kind whose icon stands for a whole family. */
export const mainKindOf = (family: Family) => Object.keys(KINDS).find(kind => familyOf(kind) === family)!

/** `Order` for `com.noleme.Shop$Order`. */
export function shortType(type: string): string {
  if (type === '[B')
    return 'bytes'
  return type === 'java.lang.Object' ? 'anything' : type.split(/[.$]/).pop()!
}
