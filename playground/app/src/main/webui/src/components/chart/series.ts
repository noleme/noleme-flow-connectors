import { hueOf, paletteOf } from '@/components/chart/colors'
import { numberOf } from '@/components/chart/numbers'
import { textOf } from '@/components/chart/tip'
import type { Bars, Lines, Row } from '@/domain/chart'

/** As many as there are colours, and as small charts that someone can look at together. */
const [MOST_COLORS, MOST_APART] = [8, 24]
const ISO = /^\d{4}-\d{2}(-\d{2}([T ]\d{2}:\d{2}(:\d{2}(\.\d+)?)?(Z|[+-]\d{2}:?\d{2})?)?)?$/

export type Along = 'time' | 'number' | 'name'

/** What a column that goes along has: dates and months in the ISO format, numbers, or anything else. */
export function alongOf(values: unknown[]): Along {
  if (values.length && values.every(value => typeof value === 'string' && ISO.test(value)))
    return 'time'
  return values.length && values.every(value => typeof value === 'number') ? 'number' : 'name'
}

/** One that doesn't tell its time zone is in UTC, as the axis is. */
export function timeOf(text: string): Date {
  const iso = text.replace(' ', 'T')
  return new Date(iso.includes('T') && !/(Z|[+-]\d{2}:?\d{2})$/.test(iso) ? `${iso}Z` : iso)
}

/** Time and numbers go forward, whatever the order of the table. Names stay in it. */
export function inOrder<T>(all: T[], valueOf: (one: T) => unknown): T[] {
  switch (alongOf(all.map(valueOf))) {
    case 'time': return all.map(one => ({ one, at: +timeOf(String(valueOf(one))) })).sort((one, other) => one.at - other.at).map(({ one }) => one)
    case 'number': return all.toSorted((one, other) => numberOf(valueOf(one)) - numberOf(valueOf(other)))
    case 'name': return all
  }
}

/** A bar or a line of each place: a column, or what a column tells apart. `isOther` if it's one of those without a colour of their own. */
export interface Series { name: string; color: string; isOther?: boolean }
/** Where some numbers are along: a row, or several with the same value there when a column tells them apart. */
export interface Place { along: unknown; rows: Row[]; values: Map<Series, number> }
export interface Compared { along: Along; places: Place[]; series: Series[]; left: number }

/** `left` is how many have no chart, when there are too many for one each. */
export function comparedOf(chart: Bars | Lines, isDark: boolean): Compared {
  const rows = inOrder(chart.rows.shown, row => row[chart.x])
  const { places, series, left = 0 } = chart.color ? toldApart(chart, rows, chart.color, isDark) : byColumn(chart, rows, isDark)
  return { along: alongOf(rows.map(row => row[chart.x])), places, series, left }
}

function byColumn(chart: Bars | Lines, rows: Row[], isDark: boolean): Omit<Compared, 'along'> {
  const base = hueOf(chart.shades, isDark)
  const series = chart.y.map((name, index): Series => ({ name, color: chart.y.length === 1 || chart.apart ? base : paletteOf(isDark).series[index]! }))
  const valuesOf = (row: Row) => new Map(series.map((one): [Series, number] => [one, numberOf(row[one.name])]).filter(([, value]) => !Number.isNaN(value)))
  return { places: rows.map(row => ({ along: row[chart.x], rows: [row], values: valuesOf(row) })), series, left: 0 }
}

/** The numbers of the same name at the same place are added up. */
function toldApart(chart: Bars | Lines, rows: Row[], color: string, isDark: boolean): Omit<Compared, 'along'> {
  const { series: colors, others } = paletteOf(isDark)
  const y = chart.y[0]!
  const nameOf = (row: Row) => textOf(row[color])
  const weights = new Map<string, number>()
  for (const row of rows)
    weights.set(nameOf(row), (weights.get(nameOf(row)) ?? 0) + Math.abs(numberOf(row[y]) || 0))
  const most = chart.apart ? MOST_APART : weights.size > MOST_COLORS ? MOST_COLORS - 1 : MOST_COLORS
  /* By name, for one to have the same colour in the next run */
  const named = [...weights].sort(([, one], [, other]) => other - one).slice(0, most).map(([name]) => name)
    .sort((one, other) => one.localeCompare(other, undefined, { numeric: true }))
    .map((name, index): Series => ({ name, color: chart.apart ? hueOf(chart.shades, isDark) : colors[index]! }))
  const byName = new Map(named.map(one => [one.name, one]))
  const left = weights.size - named.length
  if (left && !chart.apart) {
    /* What is added up goes together. Lines may be of what can't be, such as prices */
    const together: Series = { name: 'Others', color: others, isOther: true }
    for (const name of weights.keys())
      if (!byName.has(name))
        byName.set(name, chart.type === 'bars' || chart.stacked ? together : { name, color: others, isOther: true })
  }

  const places = new Map<string, Place>()
  for (const row of rows) {
    const key = textOf(row[chart.x])
    const place = places.get(key) ?? { along: row[chart.x], rows: [], values: new Map<Series, number>() }
    places.set(key, place)
    place.rows.push(row)
    const one = byName.get(nameOf(row))
    const value = numberOf(row[y])
    if (one && !Number.isNaN(value))
      place.values.set(one, (place.values.get(one) ?? 0) + value)
  }
  return { places: [...places.values()], series: [...new Set(byName.values())], left: chart.apart ? left : 0 }
}

/** Each number as its part, in %, of those of its place, or of all of them when there is one for each place. */
export function sharesOf(places: Place[]): Place[] {
  const isOneEach = places.every(({ values }) => values.size < 2)
  const sumOf = (some: Place[]) => some.flatMap(place => [...place.values.values()]).reduce((sum, value) => sum + Math.abs(value), 0)
  const all = sumOf(places)
  return places.map(place => {
    const whole = isOneEach ? all : sumOf([place])
    return { ...place, values: new Map([...place.values].map(([one, value]) => [one, whole ? value / whole * 100 : 0])) }
  })
}
