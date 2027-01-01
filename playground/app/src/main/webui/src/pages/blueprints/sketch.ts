import type { FlowDefinition, Place } from '@/domain/flow'
import { conditions, refs, stepOf } from '@/pages/flow/model/edit'
import { arrange } from '@/pages/flow/model/layout'

/** A flow as a few squares: no name, port nor setting. */
export interface Sketch {
  steps: (Place & { name: string; type: string })[]
  /** The path of each link. */
  links: string[]
  viewBox: string
}

/** Of the square of a step. */
export const SIDE = 40
const GAP = { x: 30, y: 16 }
const MARGIN = 20
/** A short flow isn't drawn larger than a long one. */
const LEAST = { width: 480, height: 150 }

export function sketchOf(definition: FlowDefinition): Sketch {
  const steps = definition.steps ?? {}
  const names = Object.keys(steps)
  const before = (name: string) => [...new Set([...refs(steps[name]!), ...conditions(steps[name]!).map(([, ref]) => ref)].map(stepOf))].filter(from => Object.hasOwn(steps, from))
  /* Every link leaves from the middle of a square, and arrives there */
  const ties = names.flatMap(name => before(name).map(from => ({ from, to: name, out: SIDE / 2, into: SIDE / 2 })))
  const places = arrange(names, ties, () => ({ width: SIDE, height: SIDE, first: SIDE / 2 }), GAP)

  const links = names.flatMap(name => before(name).map(from => {
    const start = places.get(from)!, end = places.get(name)!
    const y = start.y + SIDE / 2, toY = end.y + SIDE / 2, middle = (start.x + SIDE + end.x) / 2
    return `M${start.x + SIDE} ${y}C${middle} ${y} ${middle} ${toY} ${end.x} ${toY}`
  }))

  const all = [...places.values()]
  const right = Math.max(0, ...all.map(place => place.x + SIDE)), top = Math.min(0, ...all.map(place => place.y)), bottom = Math.max(0, ...all.map(place => place.y + SIDE))
  const width = Math.max(LEAST.width, right + 2 * MARGIN), height = Math.max(LEAST.height, bottom - top + 2 * MARGIN)
  return {
    steps: names.map(name => ({ name, type: steps[name]!.type ?? '', ...places.get(name)! })),
    links,
    viewBox: [(right - width) / 2, (top + bottom - height) / 2, width, height].join(' '),
  }
}
