import type { Place } from '@/domain/flow'

export interface Size { width: number; height: number }

const GAP = { x: 64, y: 22 }

/**
 * Columns from left to right: each step after those before it, next to them if it can.
 *
 * @param before the steps that one takes its values from
 */
export function arrange(names: string[], before: (name: string) => string[], size: (name: string) => Size, gap = GAP): Map<string, Place> {
  const depth = columnsOf(names, before)
  const { columns, follows } = withDetours(names, before, depth)

  const places = new Map<string, Place>(), centres = new Map<string, number>()
  let x = 0
  for (const column of columns) {
    const wanted = (name: string) => {
      const from = follows.get(name)!.flatMap(other => centres.get(other) ?? [])
      return from.length ? from.reduce((a, b) => a + b) / from.length : null
    }
    /* Among those that want the same place, a detour takes the middle: at the end, it would pull down all that follows */
    const own = column.filter(name => depth.has(name))
    const rank = (name: string) => depth.has(name) ? own.indexOf(name) : (own.length - 1) / 2
    const order = column.map(name => ({ name, centre: wanted(name), rank: rank(name) })).sort((a, b) => (a.centre ?? Infinity) - (b.centre ?? Infinity) || a.rank - b.rank)
    /* A lone step beside a detour: the link is drawn halfway between them, so it needs room for the step on its side */
    const roomOf = (centre: number | null) => {
      const beside = order.filter(one => depth.has(one.name) && centre !== null && one.centre !== null && Math.abs(one.centre - centre) < 1)
      return beside.length === 1 ? size(beside[0]!.name).height + 2 * gap.y : 4
    }
    let free = -Infinity
    for (const { name, centre } of order) {
      const height = depth.has(name) ? size(name).height : roomOf(centre)
      const y = centre === null ? Math.max(free, 0) : Math.max(free, centre - height / 2)
      centres.set(name, y + height / 2)
      free = y + height + gap.y
    }
    /* Around what they follow, rather than below it */
    const moved = order.flatMap(({ name, centre }) => centre === null ? [] : [centres.get(name)! - centre])
    const shift = moved.length ? moved.reduce((a, b) => a + b) / moved.length : 0
    for (const { name } of order) {
      centres.set(name, centres.get(name)! - shift)
      if (depth.has(name))
        places.set(name, { x, y: centres.get(name)! - size(name).height / 2 })
    }
    x += Math.max(0, ...column.filter(name => depth.has(name)).map(name => size(name).width)) + gap.x
  }
  const top = Math.min(...[...places.values()].map(place => place.y))
  return new Map([...places].map(([name, place]) => [name, { ...place, y: place.y - top }]))
}

/**
 * Those that someone put somewhere stay there. The others go where they would be without them, or below if it's taken.
 */
export function settle(names: string[], arranged: Map<string, Place>, size: (name: string) => Size, layout: Record<string, Place>): Map<string, Place> {
  const places = new Map(names.filter(name => layout[name]).map(name => [name, layout[name]!]))
  for (const name of names.filter(one => !places.has(one)))
    places.set(name, freePlace(arranged.get(name)!, size(name), [...places].map(([other, place]) => ({ ...place, ...size(other) }))))
  return places
}

/** The first one from there down that has room. */
export function freePlace(wanted: Place, { width, height }: Size, taken: (Place & Size)[]): Place {
  const MARGIN = 8, { x } = wanted
  let { y } = wanted
  const isOver = (one: Place & Size) => x < one.x + one.width + MARGIN && one.x < x + width + MARGIN && y < one.y + one.height + MARGIN && one.y < y + height + MARGIN
  for (let over = taken.find(isOver); over; over = taken.find(isOver))
    y = over.y + over.height + GAP.y
  return { x, y }
}

function columnsOf(names: string[], before: (name: string) => string[]): Map<string, number> {
  const depth = new Map<string, number>()
  /* A step that follows itself is a mistake to show, not a reason to run forever */
  const visit = (name: string, path: Set<string>): number => {
    if (path.has(name))
      return 0
    if (!depth.has(name)) {
      path.add(name)
      depth.set(name, Math.max(-1, ...before(name).map(from => visit(from, path))) + 1)
      path.delete(name)
    }
    return depth.get(name)!
  }
  names.forEach(name => visit(name, new Set()))

  /* What follows nothing goes next to what it's for */
  for (const name of names.filter(one => !before(one).length)) {
    const next = names.filter(other => before(other).includes(name)).map(other => depth.get(other)!)
    if (next.length)
      depth.set(name, Math.max(0, Math.min(...next) - 1))
  }
  return depth
}

/** A link that skips columns takes a place in each of them, for no step to be over it. */
function withDetours(names: string[], before: (name: string) => string[], depth: Map<string, number>) {
  const columns: string[][] = [], follows = new Map<string, string[]>()
  for (const name of names)
    (columns[depth.get(name)!] ??= []).push(name)
  for (const name of names) {
    follows.set(name, before(name).map(from => {
      let last = from
      for (let column = depth.get(from)! + 1; column < depth.get(name)!; column++) {
        const next = `${from}>${column}`
        if (!follows.has(next)) {
          follows.set(next, [last]);
          (columns[column] ??= []).push(next)
        }
        last = next
      }
      return last
    }))
  }
  return { columns: Array.from(columns, column => column ?? []), follows }
}
