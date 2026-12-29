import * as Plot from '@observablehq/plot'
import { coloringOf, hueOf, inkOn, type Key } from '@/components/chart/colors'
import { labelOf, numberOf, tickOf, writerOf } from '@/components/chart/numbers'
import { alongOf, comparedOf, inOrder, sharesOf, timeOf, type Along, type Compared, type Place, type Series } from '@/components/chart/series'
import { textOf, type Told } from '@/components/chart/tip'
import type { Bars, Boxes, Cells, Level, Lines, Points, Ranges, Row } from '@/domain/chart'

export type Plotted = Bars | Lines | Points | Cells | Ranges | Boxes
export interface Room { width: number; height: number; isDark: boolean }
type Drawing = SVGSVGElement | HTMLElement
/** What a mark is made of, for the page to tell what is pointed at. */
interface Pointed { tell: () => Told }

const [THICKEST, APART] = [24, 8]
const LONGEST_NAME = 26
/** Values at the end of the bars are easy to read, until there are too many. */
const MOST_VALUES = 40
const SURFACE = 'var(--surface)'

const short = (name: string, longest = LONGEST_NAME) => name.length > longest ? `${name.slice(0, longest - 1)}…` : name
/** Those that go down leave most of the width to what is drawn. */
const namesDown = (names: string[], width: number) => names.map(name => short(name, Math.max(8, Math.min(LONGEST_NAME, Math.floor(width / 20)))))

/** As tall as it takes for names to go down, where they can be read. Any other has the height that it's given. */
export const isTall = (chart: Plotted): boolean =>
  chart.type === 'cells' || chart.type === 'boxes' || chart.type === 'bars' && alongOf(chart.rows.shown.map(row => row[chart.x])) === 'name'

/**
 * `plot.value` is what is pointed at, and each change is an `input` event.
 * @param part of a chart whose series have a small one each: which one
 */
export function plotOf(chart: Plotted, room: Room, part?: number): Drawing {
  switch (chart.type) {
    case 'bars': return bars(chart, room, part)
    case 'lines': return lines(chart, room, part)
    case 'points': return points(chart, room)
    case 'cells': return cells(chart, room)
    case 'ranges': return ranges(chart, room)
    case 'boxes': return boxes(chart, room)
  }
}

export const pointedAt = (plot: Drawing): Told | null => (plot as Drawing & { value?: Pointed | null }).value?.tell() ?? null

/** What the colours stand for. One alone is named by its axis. */
export function keyOf(chart: Plotted, isDark: boolean): Key | null {
  switch (chart.type) {
    case 'points':
    case 'cells': return coloringOf(chart, isDark).key
    case 'ranges':
    case 'boxes': return null
    case 'bars':
    case 'lines': {
      const { series } = comparedOf(chart, isDark)
      const other = series.find(one => one.isOther)
      return chart.apart || series.length === 1 ? null : { type: 'names', names: [...series.filter(one => !one.isOther), ...other ? [{ name: 'Others', color: other.color }] : []] }
    }
  }
}

const common = ({ width, height }: Room) => ({
  width, height, marginTop: 28, marginRight: 20,
  style: { background: 'none', color: 'var(--text-muted)', fontFamily: 'var(--sans)', fontSize: '12px', overflow: 'visible' },
})
const grid = { stroke: 'var(--border)', strokeOpacity: 1 }
/** About how many numbers an axis has room for. The lines of the grid are at the same ones. */
const alongTicks = (width: number) => Math.max(3, Math.round(width / 160))
/** There is nothing between two whole numbers, such as years. */
const ticksAmong = (numbers: number[], width: number) => numbers.every(Number.isInteger) ? Math.min(alongTicks(width), Math.max(1, Math.max(...numbers) - Math.min(...numbers))) : alongTicks(width)
const upTicks = (height: number) => Math.max(3, Math.round(height / 90))
const zero = { stroke: 'var(--text-dim)' }
const marginFor = (texts: string[]) => 14 + 7 * Math.max(4, ...texts.map(text => text.length))
const own = (value: string) => ({ value, scale: null })
const over = { fill: 'var(--text)', fillOpacity: 0.07, maxRadius: Infinity }

/** The names that have room along: all of them, shortened if they have to be, or else one in several. */
function namesAlong(names: string[], width: number, along: Along): { at: number; text: string }[] {
  const room = Math.floor((width / names.length - 14) / 7)
  if (along === 'name' && room >= 5)
    return names.map((name, at) => ({ at, text: short(name, room) }))
  const every = Math.ceil(names.length * (Math.max(1, ...names.map(name => short(name).length)) * 7 + 14) / width)
  return names.map((name, at) => ({ at, text: short(name) })).filter(({ at }) => at % every === 0)
}

/** @param label what they are, for numbers, which don't tell it */
const axisOf = (names: { at: number; text: string }[], label: string | null) =>
  Plot.axisX(names.map(({ at }) => at), { text: names.map(({ text }) => text), tickSize: 0, label, labelArrow: 'none' })

/** Dashed, across the chart, with what it is and its number at its end. */
function levelMarks(levels: Level[] | undefined, axis: 'x' | 'y', unit?: string | null): Plot.Markish[] {
  if (!levels?.length)
    return []
  const line = { stroke: 'var(--text-muted)', strokeWidth: 1.5, strokeDasharray: '6 4' }
  const label = { text: ({ at, name }: Level) => `${name ?? ''} ${writerOf([at], unit)(at)}`.trim(), fill: 'var(--text)', stroke: SURFACE, strokeWidth: 4 }
  return axis === 'y'
    ? [Plot.ruleY(levels, { y: 'at', ...line }), Plot.text(levels, { y: 'at', ...label, frameAnchor: 'right', textAnchor: 'end', dy: -8 })]
    : [Plot.ruleX(levels, { x: 'at', ...line }), Plot.text(levels, { x: 'at', ...label, frameAnchor: 'top', dy: -10 })]
}

/** What bars and lines are drawn from: the places along, with their numbers as they are shown. */
interface Shown extends Compared { write: (value: number) => string; unit?: string | null; label: string | null; tell: (at: number) => Told }

function shownOf(chart: Bars | Lines, isDark: boolean, part?: number): Shown {
  const compared = comparedOf(chart, isDark)
  const isShare = chart.type === 'bars' && chart.share
  const unit = isShare ? '%' : chart.about.unit
  const series = part === undefined ? compared.series : [compared.series[part]!]
  const places = isShare ? sharesOf(compared.places) : compared.places
  const numbersOf = (all: Place[]) => all.flatMap(place => series.flatMap(one => place.values.get(one) ?? []))
  const [write, writeAmount] = [writerOf(numbersOf(places), unit, isShare ? 1 : undefined), writerOf(numbersOf(compared.places), chart.about.unit)]
  const named = series.filter(one => !one.isOther || one.name === 'Others')
  const tell = (at: number): Told => {
    const { along, rows, values } = places[at]!
    const others = chart.type === 'lines' ? [...values.keys()].filter(one => series.includes(one) && !named.includes(one)).length : 0
    return {
      rows: part === undefined || !chart.color ? rows : rows.filter(row => textOf(row[chart.color!]) === series[0]!.name),
      name: textOf(along),
      values: [
        ...named.flatMap(one => {
          const value = values.get(one)
          return value === undefined ? [] : [{ value: isShare ? `${write(value)} (${writeAmount(compared.places[at]!.values.get(one)!)})` : write(value), what: one.name, ...series.length > 1 ? { color: one.color } : {} }]
        }),
        ...others ? [{ value: String(others), what: others === 1 ? 'other' : 'others' }] : [],
      ],
    }
  }
  const name = chart.color ? chart.y[0]! : series.length === 1 && part === undefined ? series[0]!.name : null
  return { ...compared, places, series, write, unit, label: labelOf(name, unit), tell }
}

/** Those that each have a small chart, and are of the same column, have the same scale. */
function scaleOf(chart: Bars | Lines, isDark: boolean, part?: number): { domain?: [number, number] } {
  if (part === undefined || !chart.color)
    return {}
  const numbers = comparedOf(chart, isDark).places.flatMap(place => [...place.values.values()])
  const [low, high] = [numbers.reduce((least, one) => Math.min(least, one), Infinity), numbers.reduce((most, one) => Math.max(most, one), -Infinity)]
  return { domain: chart.type === 'bars' ? [Math.min(0, low), Math.max(0, high)] : [low, high] }
}

export interface Bar { at: number; start: number; end: number; from: number; to: number; color: string }

/**
 * Each place has one unit along, and its bars are in it: side by side, or on top of each other, those under zero apart.
 *
 * @param pixels how many a place has
 */
export function barsOf(places: Pick<Place, 'values'>[], series: Series[], stacked: boolean, pixels: number): Bar[] {
  const lanes = stacked ? 1 : series.length
  const thickness = Math.min(THICKEST / pixels, (1 - Math.min(APART / pixels, 0.3)) / lanes)
  return places.flatMap(({ values }, at) => {
    const ends = { over: 0, under: 0 }
    return series.flatMap((one, index) => {
      const value = values.get(one)
      if (value === undefined)
        return []
      const side = value < 0 ? 'under' : 'over'
      const from = stacked ? ends[side] : 0
      ends[side] = from + value
      const start = at + (stacked ? -0.5 : index - lanes / 2) * thickness
      return [{ at, start, end: start + thickness, from, to: from + value, color: one.color }]
    })
  })
}

function bars(chart: Bars, room: Room, part?: number): Drawing {
  const { width, height, isDark } = room
  const { along, places, series, write, unit, label, tell } = shownOf(chart, isDark, part)
  /* A colour may only tell something about each name, such as its country */
  const isOneEach = series.length === 1 || places.every(({ values }) => values.size < 2)
  const stacked = chart.stacked && !isOneEach
  const names = places.map(place => textOf(place.along))
  const pointed = places.map((_, at) => ({ at, tell: () => tell(at) }))
  const domain = [-0.5, places.length - 0.5]
  /* The parts of a bar may add up to a little more than 100, and the scale would go on to 110 */
  const isWhole = stacked && chart.share && places.every(({ values }) => [...values.values()].every(value => value >= 0))
  const scale = { ...isWhole ? { domain: [0, 100] } : scaleOf(chart, isDark, part), label, labelArrow: 'none' as const, nice: true, tickFormat: tickOf }

  if (along === 'name') {
    const lane = (stacked || isOneEach ? THICKEST : Math.max(10, THICKEST - 3 * series.length) * series.length) + APART
    const all = barsOf(places, series, stacked || isOneEach, lane)
    const values = isOneEach && places.length <= MOST_VALUES ? all.map(one => ({ ...one, text: write(one.to) })) : []
    const marginBefore = values.some(({ to }) => to < 0) ? marginFor(values.map(({ text }) => text)) : 0
    const shorts = namesDown(names, width)
    return Plot.plot({
      ...common(room), height: places.length * lane + (label ? 66 : 50), marginTop: 20, marginBottom: label ? 46 : 30,
      marginLeft: marginFor(shorts), marginRight: values.length ? marginFor(values.map(({ text }) => text)) : 20,
      x: { ...scale, ticks: alongTicks(width), insetLeft: marginBefore },
      y: { domain, reverse: true, label: null, axis: null },
      marks: [
        Plot.gridX({ ...grid, ticks: alongTicks(width) }),
        Plot.rect(pointed, Plot.pointerY({ y1: one => one.at - 0.5, y2: one => one.at + 0.5, ...over })),
        Plot.rect(all, { x1: 'from', x2: 'to', y1: 'start', y2: 'end', fill: own('color'), rx2: stacked ? 0 : 4, insetTop: 1, insetBottom: 1, insetRight: stacked ? 2 : 0 }),
        Plot.text(values.filter(one => one.to >= 0), { x: 'to', y: 'at', text: 'text', textAnchor: 'start', dx: 6, fill: 'var(--text)' }),
        Plot.text(values.filter(one => one.to < 0), { x: 'to', y: 'at', text: 'text', textAnchor: 'end', dx: -6, fill: 'var(--text)' }),
        Plot.ruleX([0], zero),
        ...levelMarks(chart.levels, 'x', unit),
        Plot.axisY(names.map((_, at) => at), { text: shorts, tickSize: 0, fill: 'var(--text)' }),
      ],
    })
  }

  const shownNames = namesAlong(names, width - 80, along)
  const all = barsOf(places, series, stacked || isOneEach, (width - 80) / places.length)
  return Plot.plot({
    ...common(room),
    marginLeft: 60, marginBottom: along === 'number' ? 40 : 34,
    x: { domain, label: null, axis: null },
    y: { ...scale, ticks: upTicks(height) },
    marks: [
      Plot.gridY({ ...grid, ticks: upTicks(height) }),
      Plot.rect(pointed, Plot.pointerX({ x1: one => one.at - 0.5, x2: one => one.at + 0.5, ...over })),
      Plot.rect(all, { x1: 'start', x2: 'end', y1: 'from', y2: 'to', fill: own('color'), ry2: stacked ? 0 : 4, insetLeft: all.length > 200 ? 0 : 1, insetRight: 1, insetTop: stacked ? 2 : 0 }),
      Plot.ruleY([0], zero),
      ...levelMarks(chart.levels, 'y', unit),
      axisOf(shownNames, along === 'number' ? chart.x : null),
    ],
  })
}

function lines(chart: Lines, room: Room, part?: number): Drawing {
  const { width, height, isDark } = room
  const { along, places, series, unit, label, tell } = shownOf(chart, isDark, part)
  const atOf = (place: Place, index: number) => along === 'time' ? timeOf(String(place.along)) : along === 'number' ? numberOf(place.along) : index
  const pointed = places.map((place, index) => ({ at: atOf(place, index), values: place.values, tell: () => tell(index) }))
  const names = namesAlong(places.map(place => textOf(place.along)), width - 80, along)
  /* A column has a gap where it has no value. One name among several just isn't there: its line goes on */
  const ofEach = new Map(series.map(one => [one, [] as { at: number | Date; value: number; one: Series }[]]))
  for (const { at, values } of pointed)
    for (const one of chart.color && !chart.stacked ? values.keys() : series)
      ofEach.get(one)?.push({ at, value: values.get(one) ?? (chart.stacked ? 0 : NaN), one })
  const [others, named] = [series.filter(one => one.isOther), series.filter(one => !one.isOther)]
  const stroke = { strokeWidth: 2, strokeLinejoin: 'round', strokeLinecap: 'round' } as const
  const all = [...ofEach.values()]
  /* No line leads to them */
  const alone = all.flatMap(some => some.filter(({ value }, at) => !Number.isNaN(value) && Number.isNaN(some[at - 1]?.value ?? NaN) && Number.isNaN(some[at + 1]?.value ?? NaN)))
  const stack = { x: 'at', y: 'value', z: ({ one }: { one: Series }) => one.name }
  const colorOf = { value: ({ one }: { one: Series }) => one.color, scale: null }

  return Plot.plot({
    ...common(room),
    marginLeft: 60, marginBottom: 34,
    x: { type: along === 'time' ? 'utc' : 'linear', label: along === 'number' ? chart.x : null, labelArrow: 'none', ...along === 'name' ? { domain: [-0.5, places.length - 0.5], axis: null } : along === 'number' ? { tickFormat: tickOf, ticks: ticksAmong(places.map(place => numberOf(place.along)), width) } : { ticks: alongTicks(width) } },
    y: { ...scaleOf(chart, isDark, part), label, labelArrow: 'none', nice: true, tickFormat: tickOf, ticks: upTicks(height) },
    marks: [
      Plot.gridY({ ...grid, ticks: upTicks(height) }),
      along === 'name' ? axisOf(names, null) : null,
      ...levelMarks(chart.levels, 'y', unit),
      Plot.ruleX(pointed, Plot.pointerX({ x: 'at', stroke: 'var(--text-dim)', maxRadius: Infinity })),
      ...chart.stacked
        ? [Plot.areaY(all.flat(), Plot.stackY({ ...stack, fill: colorOf, fillOpacity: 0.3 })), Plot.line(all.flat(), Plot.stackY2({ ...stack, stroke: colorOf, ...stroke })), Plot.ruleY([0], zero)]
        : [
            Plot.line(others.flatMap(one => ofEach.get(one)!), { x: 'at', y: 'value', z: ({ one }) => one.name, stroke: colorOf, strokeOpacity: 0.5, strokeWidth: 1 }),
            ...named.map(one => Plot.line(ofEach.get(one)!, { x: 'at', y: 'value', stroke: one.color, ...stroke })),
            Plot.dot(alone, { x: 'at', y: 'value', fill: colorOf, r: 3 }),
            ...named.map(one => Plot.dot(pointed, Plot.pointerX({ x: 'at', y: ({ values }) => values.get(one) ?? NaN, fill: one.color, stroke: SURFACE, strokeWidth: 2, r: 5, maxRadius: Infinity }))),
          ],
      /* The last to tell which place is pointed at: a line may have no value there */
      Plot.ruleX(pointed, Plot.pointerX({ x: 'at', strokeOpacity: 0, maxRadius: Infinity })),
    ],
  })
}

function points(chart: Points, room: Room): Drawing {
  const { of } = coloringOf(chart, room.isDark)
  const columns = [...new Set([chart.x, chart.y, chart.size, chart.color].filter(column => column !== null))]
  const tellOf = (row: Row) => (): Told => ({ rows: [row], values: columns.filter(column => row[column] !== undefined).map(column => ({ value: textOf(row[column]), what: column })) })
  const pointed = chart.rows.shown.map(row => ({ tell: tellOf(row), x: numberOf(row[chart.x]), y: numberOf(row[chart.y]), size: chart.size ? numberOf(row[chart.size]) : 0, color: of(row) }))
  const ticks = ticksAmong(pointed.map(({ x }) => x), room.width)
  return Plot.plot({
    ...common(room),
    marginLeft: 60, marginBottom: 40, inset: 8,
    x: { label: chart.x, labelArrow: 'none', nice: true, tickFormat: tickOf, ticks },
    y: { label: chart.y, labelArrow: 'none', nice: true, tickFormat: tickOf, ticks: upTicks(room.height) },
    r: { range: [3, 16] },
    marks: [
      Plot.gridX({ ...grid, ticks }), Plot.gridY({ ...grid, ticks: upTicks(room.height) }),
      Plot.dot(pointed, { x: 'x', y: 'y', r: chart.size ? 'size' : 4, fill: own('color'), fillOpacity: 0.75, stroke: SURFACE, strokeWidth: 1 }),
      Plot.dot(pointed, Plot.pointer({ x: 'x', y: 'y', r: chart.size ? 'size' : 6, fill: 'none', stroke: 'var(--text)', strokeWidth: 2 })),
    ],
  })
}

const LANE = 30

/** Numbers go forward here even as the texts of a file: their order in the table tells nothing. */
function forward<T>(all: T[], valueOf: (one: T) => unknown): T[] {
  const numberIn = (one: T) => Number(String(valueOf(one) ?? '').trim() || NaN)
  return all.some(one => Number.isNaN(numberIn(one))) ? inOrder(all, valueOf) : all.toSorted((one, other) => numberIn(one) - numberIn(other))
}

function cells(chart: Cells, room: Room): Drawing {
  const { of } = coloringOf(chart, room.isDark)
  const { shown } = chart.rows
  const [columns, downs] = [chart.x, chart.y].map(column => forward([...new Map(shown.map(row => [textOf(row[column]), row[column]])).values()], value => value)) as [unknown[], unknown[]]
  const [across, down] = [columns, downs].map(all => new Map(all.map((value, at) => [textOf(value), at]))) as [Map<string, number>, Map<string, number>]
  const names = namesDown([...down.keys()], room.width)
  const marginLeft = marginFor(names)
  const each = (room.width - marginLeft - 20) / columns.length
  const numbers = shown.map(row => numberOf(row[chart.color]))
  const [write, writeWithUnit] = [writerOf(numbers), writerOf(numbers, chart.about.unit)]
  const pointed = shown.map(row => {
    const value = numberOf(row[chart.color])
    const [x, y, color] = [across.get(textOf(row[chart.x]))!, down.get(textOf(row[chart.y]))!, of(row)]
    return {
      x1: x - 0.5, x2: x + 0.5, y1: y - 0.5, y2: y + 0.5, x, y, color, ink: inkOn(color), text: write(value),
      tell: (): Told => ({ rows: [row], name: `${textOf(row[chart.y])}, ${textOf(row[chart.x])}`, values: [{ value: writeWithUnit(value), what: chart.color }] }),
    }
  })
  const cell = { x1: 'x1', x2: 'x2', y1: 'y1', y2: 'y2', inset: each > 6 ? 1 : 0 } as const
  const haveRoom = Math.max(...pointed.map(({ text }) => text.length)) * 7 + 8 < each
  const shownNames = namesAlong([...across.keys()], columns.length * each, alongOf(columns))
  const top = alongOf(downs) === 'number' ? 24 : 6
  return Plot.plot({
    ...common(room), height: downs.length * LANE + 46 + top, marginTop: top, marginLeft, marginBottom: 46,
    x: { domain: [-0.5, columns.length - 0.5], label: null, axis: null },
    y: { domain: [-0.5, downs.length - 0.5], reverse: true, label: null, axis: null },
    marks: [
      Plot.rect(pointed, { ...cell, fill: own('color'), rx: each > 12 ? 3 : 0 }),
      haveRoom ? Plot.text(pointed, { x: 'x', y: 'y', text: 'text', fill: own('ink') }) : null,
      Plot.rect(pointed, Plot.pointer({ ...cell, px: 'x', py: 'y', fill: 'none', stroke: 'var(--text)', strokeWidth: 2, maxRadius: Infinity })),
      Plot.axisY(names.map((_, at) => at), { text: names, tickSize: 0, fill: 'var(--text)', label: top > 6 ? chart.y : null, labelArrow: 'none' }),
      axisOf(shownNames, chart.x),
    ],
  })
}

function ranges(chart: Ranges, room: Room): Drawing {
  const shown = chart.rows.shown as { from: number; to: number; rows: number }[]
  const write = writerOf(shown.flatMap(({ from, to }) => [from, to]), chart.about.unit)
  const pointed = shown.map(range => ({ ...range, tell: (): Told => ({ rows: [], name: `${write(range.from)} to less than ${write(range.to)}`, values: [{ value: textOf(range.rows), what: range.rows === 1 ? 'row' : 'rows' }] }) }))
  const most = Math.max(...shown.map(({ rows }) => rows))
  const ticks = Math.min(upTicks(room.height), most)
  return Plot.plot({
    ...common(room),
    marginLeft: 60, marginBottom: 40,
    x: { label: labelOf(chart.x, chart.about.unit), labelArrow: 'none', tickFormat: tickOf, ticks: alongTicks(room.width) },
    y: { label: 'rows', labelArrow: 'none', nice: true, tickFormat: tickOf, ticks },
    marks: [
      Plot.gridY({ ...grid, ticks }),
      Plot.rectY(pointed, Plot.pointerX({ x1: 'from', x2: 'to', y1: 0, y2: most, ...over })),
      Plot.rect(pointed, { x1: 'from', x2: 'to', y1: 0, y2: 'rows', fill: hueOf(chart.shades, room.isDark), insetLeft: 1, insetRight: 1, ry2: 3 }),
      Plot.ruleY([0], zero),
    ],
  })
}

const SPREAD = ['highest', 'three quarters', 'median', 'quarter', 'lowest'] as const

/** From the lowest number to the highest, with a box around the middle half, and a gap in it for the median. */
function boxes(chart: Boxes, room: Room): Drawing {
  const shown = forward(chart.rows.shown, row => row.name)
  const write = writerOf(shown.flatMap(row => SPREAD.map(one => numberOf(row[one]))), chart.about.unit)
  const pointed = shown.map((row, at) => ({
    ...row, at, tell: (): Told => ({ rows: [], name: textOf(row.name), values: [...SPREAD.map(one => ({ value: write(numberOf(row[one])), what: one })), { value: textOf(row.rows), what: row.rows === 1 ? 'row' : 'rows' }] }),
  }))
  const names = namesDown(shown.map(row => textOf(row.name)), room.width)
  const color = hueOf(chart.shades, room.isDark)
  return Plot.plot({
    ...common(room), height: shown.length * LANE + 66, marginTop: 20, marginBottom: 46, marginLeft: marginFor(names),
    x: { label: labelOf(chart.x, chart.about.unit), labelArrow: 'none', nice: true, tickFormat: tickOf, ticks: alongTicks(room.width) },
    y: { domain: [-0.5, shown.length - 0.5], reverse: true, label: null, axis: null },
    marks: [
      Plot.gridX({ ...grid, ticks: alongTicks(room.width) }),
      Plot.rect(pointed, Plot.pointerY({ y1: one => one.at - 0.5, y2: one => one.at + 0.5, ...over })),
      Plot.ruleY(pointed, { x1: 'lowest', x2: 'highest', y: 'at', stroke: color, strokeWidth: 2, strokeLinecap: 'round' }),
      Plot.rect(pointed, { x1: 'quarter', x2: 'three quarters', y1: one => one.at - 0.27, y2: one => one.at + 0.27, fill: color, rx: 3 }),
      Plot.ruleX(pointed, { x: 'median', y1: one => one.at - 0.27, y2: one => one.at + 0.27, stroke: SURFACE, strokeWidth: 3 }),
      Plot.axisY(names.map((_, at) => at), { text: names, tickSize: 0, fill: 'var(--text)' }),
    ],
  })
}
