import { coloringOf, paletteOf, type Key } from '@/components/chart/colors'
import { filled, textOf, type Told } from '@/components/chart/tip'
import type { Areas, Bubbles, Hexagons, Mapped, Paths, Routes, Row } from '@/domain/chart'

/** A latitude and a longitude, in degrees. */
export type Position = [number, number]

/** Something to draw over a map. A line can have several rows along it, one for each of its positions. */
export type Mark = { told: (at: Position) => Told; color: string } & (
  | { type: 'circle'; at: Position; radius: number; name: string | null }
  | { type: 'area'; shape: Position[][][]; isEmpty: boolean }
  | { type: 'line'; positions: Position[]; width: number; arrow: { at: Position; angle: number } | null }
)

/** What the sizes stand for: circles by their radius, or lines by their width. */
export interface Sizes { type: 'circles' | 'lines'; column: string; of: { value: number; size: number }[] }

export interface Drawn { marks: Mark[]; key: Key | null; sizes: Sizes | null; reach: Position[] }

/** An area that a map can shade, the largest of its shapes first. A shape is an outline, then its holes. */
export interface Area { code: string; name: string; shape: Position[][][] }

/** @param areas those that the chart is about, once the page has them */
export function drawnOf(chart: Mapped, isDark: boolean, areas: Area[]): Drawn {
  switch (chart.type) {
    case 'bubbles': return bubblesOf(chart, isDark)
    case 'hexagons': return hexagonsOf(chart, isDark)
    case 'areas': return areasOf(chart, isDark, areas)
    case 'routes': return routesOf(chart, isDark)
    case 'paths': return pathsOf(chart, isDark)
  }
}

const positionOf = (row: Row, latitude: string, longitude: string): Position => [Number(row[latitude]), Number(row[longitude])]
/** Each column once, with what the row has of it. */
const valuesOf = (row: Row, columns: (string | null)[]) => [...new Set(columns)].flatMap(column => column && row[column] !== undefined ? [{ value: textOf(row[column]), what: column }] : [])

/** Many circles are smaller ones, which hide less of one another. */
const largest = (howMany: number) => Math.max(9, 30 * Math.min(1, (40 / howMany) ** 0.3))

function bubblesOf(chart: Bubbles, isDark: boolean): Drawn {
  const { of, key } = coloringOf(chart, isDark)
  /* The small ones are over the large ones */
  const rows = chart.rows.shown.toSorted((one, other) => Number(other[chart.size]) - Number(one[chart.size]))
  const most = Number(rows[0]?.[chart.size])
  const radiusOf = (value: number) => Math.max(2, largest(rows.length) * Math.sqrt(value / most))
  const marks = rows.map((row): Mark => {
    const name = chart.name && filled(chart.name, row)
    return { type: 'circle', at: positionOf(row, chart.latitude, chart.longitude), radius: radiusOf(Number(row[chart.size])), name, color: of(row), told: () => ({ rows: [row], name: name ?? '', values: valuesOf(row, [chart.size, chart.color]) }) }
  })
  return { marks, key, sizes: rows.length ? { type: 'circles', column: chart.size, of: examplesOf(most, [10, 3]).map(value => ({ value, size: radiusOf(value) })) } : null, reach: rows.map(row => positionOf(row, chart.latitude, chart.longitude)) }
}

/**
 * Round numbers up to the largest one, to read the others by: 1, 2 or 5, or ten times that and so on.
 * @param parts of the largest one, that the others are
 */
export function examplesOf(most: number, parts: number[]): number[] {
  const round = (value: number) => {
    const unit = 10 ** Math.floor(Math.log10(value))
    return Number(([5, 2, 1].find(times => times * unit <= value * (1 + 1e-9))! * unit).toPrecision(1))
  }
  const top = round(most)
  return [...new Set([...parts.map(part => round(top / part)), top])]
}

/** The page draws the world flat: the same distance is as many pixels there, wherever it is. The unit is the degree of longitude. */
const northOf = (latitude: number) => Math.log(Math.tan(Math.PI / 4 + Math.min(85, Math.max(-85, latitude)) * Math.PI / 360)) * 180 / Math.PI
const latitudeOf = (north: number) => Math.atan(Math.exp(north * Math.PI / 180)) * 360 / Math.PI - 90

function hexagonsOf(chart: Hexagons, isDark: boolean): Drawn {
  const { of, key } = coloringOf(chart, isDark)
  const marks = chart.rows.shown.map((row): Mark => {
    const [latitude, longitude] = positionOf(row, 'latitude', 'longitude')
    const corners = [0, 1, 2, 3, 4, 5].map((corner): Position => {
      const angle = (corner + 0.5) * Math.PI / 3
      return [latitudeOf(northOf(latitude) + Math.sin(angle) * chart.width / Math.sqrt(3)), longitude + Math.cos(angle) * chart.width / Math.sqrt(3)]
    })
    return { type: 'area', shape: [[corners]], isEmpty: false, color: of(row), told: () => ({ rows: [row], values: valuesOf(row, [chart.color, 'rows']) }) }
  })
  return { marks, key, sizes: null, reach: marks.flatMap(mark => mark.type === 'area' ? mark.shape[0]![0]! : []) }
}

/** What is overseas is on the map, and someone goes there: with it in view at first, there would be hardly anything to see. */
const isInMainlandFrance = ([latitude, longitude]: Position) => latitude > 41 && latitude < 52 && longitude > -6 && longitude < 10

function areasOf(chart: Areas, isDark: boolean, areas: Area[]): Drawn {
  const { of, key } = coloringOf(chart, isDark)
  const rows = new Map(chart.rows.shown.map(row => [chart.codes[String(row[chart.area])], row]))
  const marks = areas.map(({ code, name, shape }): Mark => {
    const row = rows.get(code)
    return { type: 'area', shape, isEmpty: !row, color: row ? of(row) : paletteOf(isDark).others, told: () => ({ rows: row ? [row] : [], name, values: row ? valuesOf(row, [chart.color]) : [] }) }
  })
  /* The largest part of each: that of France isn't in South America */
  const outlines = areas.filter(({ code }) => rows.has(code)).map(({ shape }) => shape[0]![0]!)
  const near = chart.borders === 'FRENCH_DEPARTMENTS' ? outlines.filter(([first]) => isInMainlandFrance(first!)) : []
  return { marks, key, sizes: null, reach: (near.length ? near : outlines).flat() }
}

/** Neither of them is further than half of the world from the one before: the way goes over the edge of the map rather than back across it. */
export function unrolled(positions: Position[]): Position[] {
  let turn = 0
  return positions.map(([latitude, longitude], index) => {
    const step = index ? longitude - positions[index - 1]![1] : 0
    turn -= Math.abs(step) > 180 ? Math.sign(step) * 360 : 0
    return [latitude, longitude + turn]
  })
}

const WIDEST = 9
const POINTS_OF_A_CURVE = 60

/** Bent to the left of the way it goes, so that the one back is beside it. The angle is how it ends: there is none from a place to itself. */
export function curveOf(from: Position, to: Position): { positions: Position[]; angle: number | null } {
  const [start, end] = unrolled([from, to]).map(([latitude, longitude]) => ({ x: longitude, y: northOf(latitude) })) as [{ x: number; y: number }, { x: number; y: number }]
  const [across, up] = [end.x - start.x, end.y - start.y]
  const bend = { x: (start.x + end.x) / 2 - up * 0.2, y: (start.y + end.y) / 2 + across * 0.2 }
  const positions = Array.from({ length: POINTS_OF_A_CURVE + 1 }, (_, index): Position => {
    const part = index / POINTS_OF_A_CURVE
    const at = (axis: 'x' | 'y') => (1 - part) ** 2 * start[axis] + 2 * part * (1 - part) * bend[axis] + part ** 2 * end[axis]
    return [latitudeOf(at('y')), at('x')]
  })
  /* In a page, down is up */
  return { positions, angle: across || up ? Math.atan2(-(end.y - bend.y), end.x - bend.x) * 180 / Math.PI : null }
}

function routesOf(chart: Routes, isDark: boolean): Drawn {
  const { of, key } = coloringOf(chart, isDark)
  const { size, fromName, toName } = chart
  /* The thin ones are over the wide ones */
  const rows = size ? chart.rows.shown.toSorted((one, other) => Number(other[size]) - Number(one[size])) : chart.rows.shown
  const most = size ? Number(rows[0]?.[size]) : 0
  const widthOf = (value: number) => Math.max(1.5, WIDEST * value / most)
  const marks = rows.map((row): Mark => {
    const { positions, angle } = curveOf(positionOf(row, chart.fromLatitude, chart.fromLongitude), positionOf(row, chart.toLatitude, chart.toLongitude))
    const name = [fromName, toName].flatMap(column => column && row[column] !== undefined ? [textOf(row[column])] : []).join(' → ')
    return { type: 'line', positions, width: size ? widthOf(Number(row[size])) : 2, arrow: angle === null ? null : { at: positions.at(-1)!, angle }, color: of(row), told: () => ({ rows: [row], name, values: valuesOf(row, [size, chart.color]) }) }
  })
  return { marks, key, sizes: size && rows.length ? { type: 'lines', column: size, of: examplesOf(most, [5, 2]).map(value => ({ value, size: widthOf(value) })) } : null, reach: marks.flatMap(mark => mark.type === 'line' ? mark.positions : []) }
}

function pathsOf(chart: Paths, isDark: boolean): Drawn {
  const { color } = chart
  /* The number of a bus is a name */
  const named = chart.rows.shown.map(row => color ? { ...row, [color]: String(row[color]) } : row)
  const { of, key } = coloringOf({ ...chart, rows: { ...chart.rows, shown: named } }, isDark)
  const marks = [...Map.groupBy(named, row => color ? String(row[color]) : '')].map(([name, rows]): Mark => {
    const positions = unrolled(rows.map(row => positionOf(row, chart.latitude, chart.longitude)))
    return { type: 'line', positions, width: 2.5, arrow: null, color: of(rows[0]!), told: at => {
      const row = rows[nearest(positions, at)]!
      return { rows: [row], name, values: valuesOf(row, [chart.latitude, chart.longitude]) }
    } }
  })
  /* Those that have a colour are over the others, which come first */
  const isNamed = (mark: Mark) => key?.type === 'names' && key.names.some(({ name, color }) => name !== 'Others' && color === mark.color)
  return { marks: marks.toSorted((one, other) => Number(isNamed(one)) - Number(isNamed(other))), key, sizes: null, reach: marks.flatMap(mark => mark.type === 'line' ? mark.positions : []) }
}

function nearest(positions: Position[], [latitude, longitude]: Position): number {
  const away = positions.map(([north, east]) => Math.hypot(northOf(north) - northOf(latitude), east - longitude))
  return away.indexOf(away.reduce((least, one) => Math.min(least, one)))
}

/** The file has steps on a grid rather than positions: it's a third of the size. */
export function areasIn({ grid, areas }: { grid: number; areas: { code: string; name: string; shape: number[][][] }[] }): Area[] {
  const ringOf = (steps: number[]) => {
    let [x, y] = [0, 0]
    return Array.from({ length: steps.length / 2 }, (_, index): Position => [(y += steps[2 * index + 1]!) * grid, (x += steps[2 * index]!) * grid])
  }
  return areas.map(area => ({ ...area, shape: area.shape.map(rings => rings.map(ringOf)) }))
}
