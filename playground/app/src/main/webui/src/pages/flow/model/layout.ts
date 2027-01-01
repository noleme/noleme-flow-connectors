import type { Place } from '@/domain/flow'

export interface Size { width: number; height: number }

/** What a step takes, and how far its first port is from its top. */
export interface Box extends Size { first: number }

/** A link, with how far its two ports are from the top of their steps. */
export interface Tie { from: string; to: string; out: number; into: number }

/** A step, or the place that a link takes in a column that it skips. */
interface Stop { name: string; isStep: boolean; height: number; first: number; before: Line[]; after: Line[]; index: number; row: number }
interface Line { from: Stop; to: Stop; out: number; into: number; pull: number }

const GAP = { x: 64, y: 22 }
/** What a link that skips a column takes there. */
const DETOUR = { height: 20, first: 10 }
/** How much a line wants its ends on the same row, by how many of them are detours: a long link bends near its steps, if it has to. */
const PULLS = [1, 2, 8]
/** What the lines before a step have more than those after it, when it's between two rows: it stays on that of the step that it follows. */
const LEAD = 0.25
/** More of them find a little less to cross, and take longer. This runs at each letter that is typed. */
const STARTS = 16, SWEEPS = 2, ROUNDS = 4

const sum = (all: number[]) => all.reduce((a, b) => a + b, 0)

/**
 * Columns from left to right: each step after those before it, next to them if it can. In a column, they have the order that makes the fewest
 * links cross, as far as a few tries tell. It looks at ports and not only at steps: two links to the same step cross if they come in the other
 * order than its inputs. The first ports are all on rows and half-rows, for links to be straight. The same flow always looks the same.
 */
export function arrange(names: string[], ties: Tie[], box: (name: string) => Box, gap = GAP): Map<string, Place> {
  const columns = orderOf(stopsOf(names, ties, box))
  /* A row is for the lowest step, and the others take more of them */
  const halfRow = (Math.min(...names.map(name => box(name).height)) + gap.y) / 2
  straighten(columns, halfRow, gap.y)
  const topOf = ({ row, first }: Stop) => row * halfRow - first

  const places = new Map<string, Place>()
  const top = Math.min(...columns.flat().filter(stop => stop.isStep).map(topOf))
  let x = 0
  for (const column of columns) {
    const steps = column.filter(stop => stop.isStep)
    for (const stop of steps)
      places.set(stop.name, { x, y: topOf(stop) - top })
    x += Math.max(0, ...steps.map(({ name }) => box(name).width)) + gap.x
  }
  return places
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

function stopsOf(names: string[], ties: Tie[], box: (name: string) => Box): Stop[][] {
  const depth = columnsOf(names, name => ties.filter(tie => tie.to === name).map(tie => tie.from))
  const columns: Stop[][] = Array.from({ length: Math.max(-1, ...depth.values()) + 1 }, () => [])
  const stops = new Map<string, Stop>()
  const add = (name: string, column: number, { height, first }: Omit<Box, 'width'>, isStep: boolean) => {
    const stop: Stop = { name, isStep, height, first, before: [], after: [], index: columns[column]!.length, row: 0 }
    stops.set(name, stop)
    columns[column]!.push(stop)
    return stop
  }
  const join = (from: Stop, out: number, to: Stop, into: number) => {
    const line = { from, to, out, into, pull: PULLS[Number(!from.isStep) + Number(!to.isStep)]! }
    from.after.push(line)
    to.before.push(line)
  }

  for (const name of names)
    add(name, depth.get(name)!, box(name), true)
  for (const { from, to, out, into } of ties) {
    let last = stops.get(from)!, port = out
    for (let column = depth.get(from)! + 1; column < depth.get(to)!; column++) {
      /* Links from the same port go together. No name has two spaces */
      const name = `${from} ${out} ${column}`, known = stops.get(name)
      const next = known ?? add(name, column, DETOUR, false)
      if (!known)
        join(last, port, next, DETOUR.first)
      last = next
      port = DETOUR.first
    }
    /* One that goes back, in a circle, is a mistake that has no place to ask for */
    if (depth.get(from)! < depth.get(to)!)
      join(last, port, stops.get(to)!, into)
  }
  return columns
}

/* Where a line is in a column: the index of the stop, and how far down its port is */
const start = ({ from, out }: Line) => from.index + out / (from.height + 1)
const end = ({ to, into }: Line) => to.index + into / (to.height + 1)

/** Each column follows the one before it, then the one after it, a few times. That can get stuck, so it starts again from other orders. */
function orderOf(written: Stop[][]): Stop[][] {
  let seed = 1
  const random = () => (seed = seed * 16807 % 2147483647)
  let best = written, least = crossings(written)
  for (let tries = 0; tries < STARTS && least; tries++) {
    const columns = written.map(column => tries ? sorted(column, random) : sorted(column, (_, index) => index))
    const sweep = (order: Stop[][], lines: (stop: Stop) => Line[], at: (line: Line) => number) => {
      for (const column of order)
        column.splice(0, column.length, ...sorted(column, stop => lines(stop).length ? sum(lines(stop).map(at)) / lines(stop).length : stop.index))
      const crossed = crossings(columns)
      if (crossed < least)
        [best, least] = [columns.map(column => [...column]), crossed]
    }
    for (let i = 0; i < SWEEPS; i++) {
      sweep(columns, stop => stop.before, start)
      sweep([...columns].reverse(), stop => stop.after, end)
    }
  }
  return best
}

function sorted(column: Stop[], by: (stop: Stop, index: number) => number): Stop[] {
  const order = column.map((stop, index) => ({ stop, rank: by(stop, index) })).sort((a, b) => a.rank - b.rank).map(({ stop }) => stop)
  order.forEach((stop, index) => { stop.index = index })
  return order
}

const crossings = (columns: Stop[][]): number => sum(columns.map(column => {
  const lines = column.flatMap(stop => stop.after)
  return sum(lines.map((one, index) => lines.slice(index + 1).filter(other => (start(one) - start(other)) * (end(one) - end(other)) < 0).length))
}))

/** In that order, each stop goes on the row of those that it's linked to, as far as there is room. */
function straighten(columns: Stop[][], halfRow: number, gap: number): void {
  for (let i = 1; i <= ROUNDS; i++)
    for (const column of [...columns, ...[...columns].reverse()])
      align(column, halfRow, gap, i === ROUNDS)
}

/**
 * Those that want the same row share what they have to move by, and then go together.
 *
 * @param isLast whether it's time to be on a half-row: any sooner, a small move that leads to a better place would be lost
 */
function align(column: Stop[], halfRow: number, gap: number, isLast: boolean): void {
  const groups: { stops: { stop: Stop; down: number }[]; top: number; pull: number }[] = []
  let down = 0
  for (const [index, stop] of column.entries()) {
    const former = column[index - 1]
    if (former)
      down += Math.ceil((former.height - former.first + gap + stop.first) / halfRow)
    const wanted = [...stop.before.map(({ from, pull }) => ({ row: from.row, pull: isLast ? pull + LEAD : pull })), ...stop.after.map(({ to, pull }) => ({ row: to.row, pull }))]
    /* Nothing holds one without a link: it makes room for the others */
    let group = { stops: [{ stop, down }], top: (wanted.length ? middle(wanted) : stop.row) - down, pull: sum(wanted.map(one => one.pull)) || 0.01 }
    for (let above = groups.at(-1); above && above.top > group.top; above = groups.at(-1)) {
      groups.pop()
      const pull = above.pull + group.pull
      group = { stops: [...above.stops, ...group.stops], top: (above.top * above.pull + group.top * group.pull) / pull, pull }
    }
    groups.push(group)
  }
  for (const { stops, top } of groups)
    for (const { stop, down } of stops)
      stop.row = (isLast ? Math.round(top) : top) + down
}

/** The median: with most of its lines straight, a step is easier to follow than with all of them a little bent. */
function middle(wanted: { row: number; pull: number }[]): number {
  const all = [...wanted].sort((a, b) => a.row - b.row)
  let left = sum(all.map(one => one.pull)) / 2
  const at = all.findIndex(({ pull }) => (left -= pull) <= 0)
  return left < 0 ? all[at]!.row : (all[at]!.row + all[at + 1]!.row) / 2
}
