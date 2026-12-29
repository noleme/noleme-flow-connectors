import type { Places, Row, Scale, Shades } from '@/domain/chart'

/** The shades of each go as light and as dark as those of blue, which can be told from every theme. */
interface Palette { series: string[]; others: string; shades: Record<Shades, string[]> }

/** The order of the series is what keeps two that are side by side apart, for colour-blind people too. Any two of the first three are. */
const LIGHT: Palette = {
  series: ['#257de0', '#f47230', '#00b894', '#f2a600', '#ee7fac', '#008a17', '#6a4ce2', '#ec4647'],
  others: '#80858d',
  shades: {
    BLUE: ['#84b9f3', '#6aabf1', '#519ced', '#338ced', '#257de0', '#2370cd', '#1b64be', '#1757ac', '#0f4a96', '#0e3d7e'],
    ORANGE: ['#ed9f7d', '#e88b62', '#e17746', '#dd6019', '#cc5200', '#b94a01', '#a84201', '#943a01', '#803101', '#6c2800'],
    GREEN: ['#8bc689', '#72bb71', '#59b059', '#36a53b', '#1f9728', '#178921', '#037d15', '#006e10', '#015e0d', '#004f09'],
    PINK: ['#e899b7', '#e385aa', '#db709c', '#d6588f', '#c74882', '#b63f75', '#a7356a', '#962b5d', '#822250', '#6d1b42'],
    VIOLET: ['#aea9ff', '#9f97ff', '#9184ff', '#856fff', '#795ef5', '#6d54e0', '#6248d0', '#573dbd', '#4a32a5', '#3d298b'],
    RED: ['#f7958e', '#f47f78', '#ee6762', '#eb4949', '#dd363a', '#c92d33', '#ba2129', '#a71420', '#920b19', '#7a0913'],
  },
}
const DARK: Palette = {
  series: ['#338ced', '#e76624', '#00a888', '#d28e05', '#e24d8b', '#0aac23', '#9887ef', '#eb6263'],
  others: '#8d929a',
  shades: {
    BLUE: ['#1757ac', '#1b64be', '#2370cd', '#257de0', '#338ced', '#519ced', '#6aabf1', '#84b9f3', '#9dc8f7', '#b6d5f8', '#cce3fd'],
    ORANGE: ['#963900', '#a84101', '#ba4900', '#cd5102', '#dd5f1d', '#e17747', '#e88b63', '#ed9f7e', '#f3b398', '#f5c6b2', '#fbd8c9'],
    GREEN: ['#016e11', '#017d15', '#018a18', '#02991c', '#0ba823', '#49b34b', '#67be67', '#83c981', '#9dd59b', '#b6dfb4', '#cceacb'],
    PINK: ['#9d1e59', '#af2865', '#be3470', '#d13c7c', '#df4d8a', '#e46997', '#ea7fa6', '#ef96b4', '#f5abc3', '#f7c0d1', '#fdd4e0'],
    VIOLET: ['#5b46a7', '#6751b9', '#725cc8', '#7e67db', '#8b75e8', '#9788ea', '#a599ee', '#b2aaf1', '#c2bcf5', '#d0ccf7', '#dfdcfc'],
    RED: ['#9d2b31', '#af353a', '#be3f44', '#d0484c', '#de595a', '#e37170', '#ea8683', '#ee9b97', '#f4afac', '#f6c3c0', '#fcd6d3'],
  },
}
/** Of the series, the one that each of the shades is about. */
const HUES: Record<Shades, number> = { BLUE: 0, ORANGE: 1, PINK: 4, GREEN: 5, VIOLET: 6, RED: 7 }
/** Past that, places and dots of two colours can be anywhere, and some can't be told apart. */
const MOST_NAMES = 3

export const paletteOf = (isDark: boolean): Palette => isDark ? DARK : LIGHT
/** The colour of what only has one. */
export const hueOf = (shades: Shades, isDark: boolean): string => paletteOf(isDark).series[HUES[shades]]!

/** What the colours stand for: names, or the shades of a number. */
export type Key =
  | { type: 'names'; names: { name: string; color: string }[] }
  | { type: 'shades'; column: string; from: number; to: number; shades: string[]; isLog?: boolean }

export interface Coloring { of: (row: Row) => string; key: Key | null }

/** Of what has a colour by row. The same names have the same colours whatever their order. */
export function coloringOf({ rows: { shown: rows }, color: column, shades: hue, scale }: Pick<Places, 'rows' | 'color' | 'shades'> & { scale?: Scale }, isDark: boolean): Coloring {
  const { series, others, shades: { [hue]: shades } } = paletteOf(isDark)
  if (!column)
    return { of: () => hueOf(hue, isDark), key: null }

  const values = rows.map(row => row[column]).filter(value => value !== undefined && value !== null)
  if (values.length && values.every(value => typeof value === 'number')) {
    /* A logarithm has no 0: it is as pale as the lowest of the others */
    const isLog = scale === 'LOG' && values.some(value => value > 0)
    const from = values.reduce((one, other) => isLog && one <= 0 ? other : isLog && other <= 0 ? one : Math.min(one, other))
    const to = values.reduce((one, other) => Math.max(one, other))
    const place = (value: number) => isLog ? Math.log(Math.max(value, from)) : value
    const shade = (value: number) => shades[Math.round((place(value) - place(from)) / (place(to) - place(from) || 1) * (shades.length - 1))]!
    return { of: row => typeof row[column] === 'number' ? shade(row[column]) : others, key: { type: 'shades', column, from, to, shades, ...isLog ? { isLog } : {} } }
  }

  const counts = new Map<string, number>()
  for (const value of values)
    counts.set(String(value), (counts.get(String(value)) ?? 0) + 1)
  const most = [...counts].sort(([one, some], [other, more]) => more - some || one.localeCompare(other)).slice(0, MOST_NAMES).map(([name]) => name).sort()
  const names = most.map((name, index) => ({ name, color: series[index]! }))
  const colors = new Map(names.map(({ name, color }) => [name, color]))
  const isWhole = counts.size <= MOST_NAMES && values.length === rows.length
  return { of: row => colors.get(String(row[column])) ?? others, key: { type: 'names', names: isWhole ? names : [...names, { name: 'Others', color: others }] } }
}

/** What can be read over a colour. */
export function inkOn(color: string): string {
  const [red, green, blue] = [1, 3, 5].map(at => (parseInt(color.slice(at, at + 2), 16) / 255) ** 2.2)
  return 0.2126 * red! + 0.7152 * green! + 0.0722 * blue! > 0.3 ? '#14171b' : '#ffffff'
}
