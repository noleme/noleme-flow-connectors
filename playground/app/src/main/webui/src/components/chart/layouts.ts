import dagre from '@dagrejs/dagre'
import { forceCollide, forceLink, forceManyBody, forceSimulation, forceX, forceY } from 'd3-force'
import { radiusOf, widthOf, type Network, type Point, type Thing } from '@/components/chart/network'
import type { Layout } from '@/domain/chart'

/**
 * @property rings how far each circle is from the middle, when there are some
 * @property room how many times larger the dots could be before they touch, but for a few of them
 */
export interface Placed extends Network { layout: Layout; rings: number[]; room: number }

/** Circles are wider than they are high, as the frame is: names take more room on that side. */
export const FLATNESS = 1.6
const ROW = 20
/** Between two circles, at least. */
const RING = 90
/** The part of the dots that can be over one another: all of them would be tiny for the closest two otherwise. */
const CROWDED = 0.1

/**
 * Says where each thing goes. The same network always looks the same.
 *
 * @param middle the id of what the circles go around
 * @param before where some of them were, for those that stay to be about at the same place
 * @param shape how many times wider than high the levels can be
 */
export function place(network: Network, layout: Layout, { middle, before, shape = 1 }: { middle?: string; before?: Map<string, Point>; shape?: number } = {}): Placed {
  for (const tie of network.ties)
    tie.bends = []
  const rings = layout === 'CIRCLES' ? circle(network, middle) : []
  if (layout === 'FREE')
    spread(network, before)
  if (layout === 'LEVELS')
    level(network, shape)
  return { ...network, layout, rings, room: roomOf(network.things) }
}

function roomOf(things: Thing[]): number {
  const rooms = things.map(one => things.reduce((room, other) =>
    one === other ? room : Math.min(room, Math.hypot(one.x - other.x, one.y - other.y) / (radiusOf(one) + radiusOf(other) + 1)), Infinity))
  return rooms.sort((one, other) => one - other)[Math.floor(rooms.length * CROWDED)] ?? Infinity
}

/** Those that are linked are close to one another, and the others apart. */
function spread({ things, ties }: Network, before?: Map<string, Point>): void {
  for (const thing of things)
    Object.assign(thing, before?.get(thing.id) ?? { x: NaN, y: NaN })
  forceSimulation(things)
    .force('ties', forceLink(ties.map(({ from, to }) => ({ source: from, target: to }))).distance(90))
    .force('apart', forceManyBody().strength(-260))
    .force('room', forceCollide<Thing>(thing => radiusOf(thing) + 8))
    /* What has no link to the rest would leave otherwise */
    .force('x', forceX(0).strength(0.06))
    .force('y', forceY(0).strength(0.09))
    .stop()
    .tick(300)
}

/** Links go from left to right, and a name has its own line. */
function level({ things, ties }: Network, shape: number): void {
  const graph = new dagre.graphlib.Graph<object, { width: number; height: number; x?: number; y?: number }, { points?: Point[] }>().setGraph({ rankdir: 'LR', nodesep: 4, edgesep: 10, ranksep: 70 }).setDefaultEdgeLabel(() => ({}))
  /* By number: an id could have any text */
  const ids = new Map(things.map((thing, index) => [thing, String(index)]))
  for (const [thing, id] of ids)
    graph.setNode(id, { width: 2 * radiusOf(thing) + 8 + widthOf(thing), height: Math.max(ROW, 2 * radiusOf(thing) + 4) })
  for (const { from, to } of ties)
    graph.setEdge(ids.get(from)!, ids.get(to)!)
  dagre.layout(graph)
  /* Those of a level have the same middle: their dots are in a column on its left, and the names after them */
  const columns = new Map<number, { left: number; right: number; dot: number }>()
  for (const [thing, id] of ids) {
    const { x, width } = graph.node(id)
    const { left, right, dot } = columns.get(Math.round(x!)) ?? { left: Infinity, right: -Infinity, dot: 0 }
    columns.set(Math.round(x!), { left: Math.min(left, x! - width / 2), right: Math.max(right, x! + width / 2), dot: Math.max(dot, radiusOf(thing)) })
  }
  /* They take the whole width of the frame, for the names: these keep their size when the rest gets smaller */
  const last = Math.max(1, ...[...columns.values()].map(column => column.left))
  const wider = Math.max(1, shape * Math.max(...things.map(thing => graph.node(ids.get(thing)!).y!)) / last)
  for (const column of columns.values())
    Object.assign(column, { left: wider * column.left, right: wider * column.left + column.right - column.left })
  for (const [thing, id] of ids) {
    const { x, y } = graph.node(id)
    const { left, dot } = columns.get(Math.round(x!))!
    Object.assign(thing, { x: left + dot, y })
  }
  /* A long line goes straight through the levels on its way, and turns between them */
  for (const tie of ties)
    tie.bends = graph.edge(ids.get(tie.from)!, ids.get(tie.to)!).points!.slice(1, -1).flatMap(({ x, y }) => {
      const column = columns.get(Math.round(x))
      const sides = column ? [{ x: column.left, y }, { x: column.right, y }] : []
      return tie.to.x < tie.from.x ? sides.reverse() : sides
    })
}

/** One is in the middle, and the others around it: those that are one link away, then two. */
function circle({ things, ties }: Network, middle?: string): number[] {
  const near = new Map<Thing, Thing[]>(things.map(thing => [thing, []]))
  for (const { from, to } of ties) {
    near.get(from)!.push(to)
    near.get(to)!.push(from)
  }
  const reachedFrom = (start: Thing) => {
    const reached = new Map<Thing, { far: number; by: Thing | null }>([[start, { far: 0, by: null }]])
    /* It also goes over what is added on the way: the closest ones come first */
    for (const [thing, { far }] of reached)
      for (const next of near.get(thing)!)
        if (!reached.has(next))
          reached.set(next, { far: far + 1, by: thing })
    return reached
  }
  const furthest = (reached: ReturnType<typeof reachedFrom>) => [...reached.values()].at(-1)!.far

  /* The one that is the closest to all the others that it leads to */
  const center = things.find(({ id }) => id === middle) ?? things.map(thing => ({ thing, reached: reachedFrom(thing) }))
    .reduce<{ thing: Thing; many: number; far: number } | null>((best, { thing, reached }) =>
      !best || reached.size > best.many || reached.size === best.many && furthest(reached) < best.far ? { thing, many: reached.size, far: furthest(reached) } : best, null)?.thing
  if (!center)
    return []
  const reached = reachedFrom(center)
  /* What has no link to it is outside of all the circles */
  const outside = furthest(reached) + 1
  for (const thing of things)
    if (!reached.has(thing))
      for (const [one] of reachedFrom(thing))
        reached.set(one, { far: outside, by: null })

  const around = new Map<Thing | null, Thing[]>()
  for (const [thing, { by }] of reached)
    around.set(by, [...around.get(by) ?? [], thing])
  /* Each has its part of the turn, with those that it leads to. The closer to the middle, the more a dot takes of its circle */
  const turns = new Map<Thing, number>()
  let last = 0
  const turnOf = (thing: Thing): number => {
    const [start, needed] = [last, Math.max(ROW, 2 * radiusOf(thing) + 4) / (reached.get(thing)!.far || 1)]
    const own = (around.get(thing) ?? []).map(turnOf)
    last = Math.max(last, start + needed)
    const turn = own.length ? (own[0]! + own.at(-1)!) / 2 : start + needed / 2
    turns.set(thing, turn)
    return turn
  }
  around.get(null)!.forEach(turnOf)

  const ring = Math.max(RING, last / (2 * Math.PI))
  for (const [thing, { far }] of reached) {
    const angle = 2 * Math.PI * turns.get(thing)! / last
    Object.assign(thing, { x: FLATNESS * ring * far * Math.cos(angle), y: ring * far * Math.sin(angle) })
  }
  return Array.from({ length: outside - 1 }, (_, index) => ring * (index + 1))
}
