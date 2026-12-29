import type { Placed } from '@/components/chart/layouts'
import { radiusOf, widthOf, type Point, type Thing, type Tie } from '@/components/chart/network'

/** Moves and scales what is drawn. */
export interface View extends Point { k: number }
export type Side = 'right' | 'left' | 'above' | 'below'

const NAME = 16
/** Between two lines that go together. */
const GAP = 5
const ARROW = 7
const SMALLEST = 3.5

export const at = ({ x, y }: Point, view: View): Point => ({ x: view.x + view.k * x, y: view.y + view.k * y })
export const between = (one: Point, other: Point, part: number): Point => ({ x: one.x + (other.x - one.x) * part, y: one.y + (other.y - one.y) * part })

/** How large a dot is: it gets smaller when all of them don't have enough room, and has its size for someone who looks closer. */
export const dotOf = (thing: Thing, { room }: Pick<Placed, 'room'>, { k }: View): number => Math.max(SMALLEST, radiusOf(thing) * Math.min(1, k * room))

/** Shows all of them, with room for the names on the sides. */
export function viewOf({ things, ties, layout }: Placed, width: number, height: number): View {
  const [left, right] = [Math.min(...things.map(thing => thing.x)), Math.max(...things.map(thing => thing.x))]
  /* A line can go above all of them, or below */
  const rows = [...things, ...ties.flatMap(tie => tie.bends)].map(point => point.y)
  const [top, bottom] = [Math.min(...rows), Math.max(...rows)]
  const [before, after] = layout === 'LEVELS' ? [24, 32 + Math.max(...things.map(widthOf))] : [90, 90]
  const k = Math.max(0.05, Math.min(layout === 'LEVELS' ? 1.5 : 2, (width - before - after) / (right - left || 1), (height - 60) / (bottom - top || 1)))
  return { x: before + (width - before - after) / 2 - k * (left + right) / 2, y: height / 2 - k * (top + bottom) / 2, k }
}

/**
 * The names that hide no dot and no other name, and the side of its dot that each is on: the one with the fewest links, if there is room.
 * Those with the most links are first. The others wait for a closer look, as do those that would leave the frame.
 */
export function namesThatFit(placed: Placed, view: View, frame: number): Map<string, Side> {
  const { things, ties, layout } = placed
  const links = new Map(things.map(thing => [thing, { right: 0, left: 0, above: 0, below: 0 }]))
  for (const { from, to } of ties) {
    links.get(from)![sideOf(from, to)]++
    links.get(to)![sideOf(to, from)]++
  }
  const dots = things.map(thing => ({ thing, r: dotOf(thing, placed, view), ...at(thing, view) }))
  const taken: { left: number; right: number; top: number; bottom: number; of?: Thing }[] = dots.map(({ thing, x, y, r }) => ({ left: x - r, right: x + r, top: y - r, bottom: y + r, of: thing }))
  const sides = new Map<string, Side>()
  for (const { thing, x, y, r } of dots.toSorted((one, other) => other.thing.links - one.thing.links)) {
    const width = widthOf(thing)
    const count = links.get(thing)!
    /* Links go around the names of the levels, which are all on that side */
    const all = layout === 'LEVELS' ? ['right'] as const : (['right', 'left', 'above', 'below'] as const).toSorted((one, other) => count[one] - count[other])
    for (const side of all) {
      const [left, top] = {
        right: [x + r + 4, y - NAME / 2],
        left: [x - r - 4 - width, y - NAME / 2],
        above: [x - width / 2, y - r - 2 - NAME],
        below: [x - width / 2, y + r + 2],
      }[side] as [number, number]
      const box = { left, right: left + width, top, bottom: top + NAME }
      if (box.left >= 0 && box.right <= frame && taken.every(other => other.of === thing || box.left >= other.right || box.right <= other.left || box.top >= other.bottom || box.bottom <= other.top)) {
        taken.push(box)
        sides.set(thing.id, side)
        break
      }
    }
  }
  return sides
}

function sideOf(of: Point, { x, y }: Point): Side {
  if (Math.abs(x - of.x) >= Math.abs(y - of.y))
    return x >= of.x ? 'right' : 'left'
  return y >= of.y ? 'below' : 'above'
}

/** Where a name starts, from the middle of a dot of that size. */
export function namePlace(r: number, side: Side): Point & { anchor: 'start' | 'end' | 'middle' } {
  switch (side) {
    case 'right': return { x: r + 4, y: 0, anchor: 'start' }
    case 'left': return { x: -r - 4, y: 0, anchor: 'end' }
    case 'above': return { x: 0, y: -r - 2 - NAME / 2, anchor: 'middle' }
    case 'below': return { x: 0, y: r + 2 + NAME / 2, anchor: 'middle' }
  }
}

/** What is drawn of a strand: its line, and an arrow at each end that is led to. */
export interface Line { path: string; arrows: string }

/** A line for each strand, side by side. None when a dot is over the other. */
export const linesOf = (tie: Tie, placed: Pick<Placed, 'layout' | 'room'>, view: View, names: Map<string, Side>): Line[] => {
  const dot = (thing: Thing) => dotOf(thing, placed, view)
  return placed.layout === 'LEVELS' ? curved(tie, view, dot, names) : straight(tie, view, dot)
}

const aside = (index: number, { length }: { length: number }) => (index - (length - 1) / 2) * GAP

function straight({ from, to, strands }: Tie, view: View, dot: (thing: Thing) => number): Line[] {
  const [one, other] = [at(from, view), at(to, view)]
  const length = Math.hypot(other.x - one.x, other.y - one.y)
  const [start, end] = [dot(from) + 2, length - dot(to) - 2]
  if (end - start < 2)
    return []
  const [right, down] = [(other.x - one.x) / length, (other.y - one.y) / length]
  const size = Math.min(ARROW, (end - start) / 2)
  return strands.map(({ isForth, isBack }, index) => {
    const point = (along: number, off = 0) => `${one.x + right * along - down * (off + aside(index, strands))},${one.y + down * along + right * (off + aside(index, strands))}`
    const arrow = (tip: number, back: number) => `M${point(tip)}L${point(back, size / 2)}L${point(back, -size / 2)}Z`
    return {
      path: `M${point(isBack ? start + size : start)}L${point(isForth ? end - size : end)}`,
      arrows: (isForth ? arrow(end, end - size) : '') + (isBack ? arrow(start, start + size) : ''),
    }
  })
}

/** From the end of a name to the dot of another, around what is on the way. */
function curved({ from, to, strands, bends }: Tie, view: View, dot: (thing: Thing) => number, names: Map<string, Side>): Line[] {
  const middles = bends.map(bend => at(bend, view))
  const end = (thing: Thing, next: Point) => {
    const { x, y } = at(thing, view)
    const r = dot(thing) + 3
    return next.x < x ? { x: x - r, y, way: -1 } : { x: Math.max(x + r, Math.min(next.x - 4, x + r + (names.has(thing.id) ? widthOf(thing) + 6 : 0))), y, way: 1 }
  }
  const [one, other] = [end(from, middles[0] ?? at(to, view)), end(to, middles.at(-1) ?? at(from, view))]
  return strands.map(({ isForth, isBack }, index) => {
    const off = aside(index, strands)
    const arrow = ({ x, y, way }: typeof one) => `M${x},${y + off}L${x + way * ARROW},${y + off - ARROW / 2}L${x + way * ARROW},${y + off + ARROW / 2}Z`
    const points = [{ x: one.x + (isBack ? one.way * ARROW : 0), y: one.y }, ...middles, { x: other.x + (isForth ? other.way * ARROW : 0), y: other.y }]
    const path = points.map(({ x, y }, step) => {
      if (!step)
        return `M${x},${y + off}`
      const before = points[step - 1]!
      const half = (before.x + x) / 2
      return `C${half},${before.y + off} ${half},${y + off} ${x},${y + off}`
    }).join('')
    return { path, arrows: (isForth ? arrow(other) : '') + (isBack ? arrow(one) : '') }
  })
}
