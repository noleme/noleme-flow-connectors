import { expect, it } from 'vitest'
import { hueOf, paletteOf } from '@/components/chart/colors'
import { alongOf, comparedOf, sharesOf, timeOf } from '@/components/chart/series'
import type { Bars, Lines, Row } from '@/domain/chart'

const { series: colors, others } = paletteOf(false)
const bars = (shown: Row[], more: Partial<Bars> = {}): Bars => ({ type: 'bars', about: { title: null, tooltip: null, unit: null }, x: 'month', y: ['sales'], color: null, stacked: false, share: false, apart: false, levels: [], shades: 'BLUE', rows: { shown, total: shown.length }, ...more })
const lines = (shown: Row[], more: Partial<Lines> = {}): Lines => ({ ...bars(shown), type: 'lines', ...more })
const read = (chart: Bars | Lines) => comparedOf(chart, false).places.map(({ along, values }) => [along, Object.fromEntries([...values].map(([{ name }, value]) => [name, value]))])
const SALES = [
  { month: '2026-02', shop: 'Rennes', sales: 6 }, { month: '2026-01', shop: 'Rennes', sales: 5 }, { month: '2026-01', shop: 'Brest', sales: 3 },
  { month: '2026-01', shop: 'Brest', sales: 1 }, { month: '2026-02', shop: 'Brest' },
]
const shops = (howMany: number) => Array.from({ length: howMany }, (_, index) => ({ month: '2026-01', shop: `shop ${index + 1}`, sales: index + 1 }))

it('knows dates, numbers and names', () => {
  expect(['2026-12', '2026-12-27', '2026-12-27T01:02:03.5Z', '2026-12-27 01:02'].map(text => alongOf([text]))).toEqual(['time', 'time', 'time', 'time'])
  expect([alongOf([1, 2]), alongOf(['2026-12', 'x']), alongOf(['35']), alongOf([])]).toEqual(['number', 'name', 'name', 'name'])
  expect(timeOf('2026-12-27 01:02').toISOString()).toBe('2026-12-27T01:02:00.000Z')
  expect(timeOf('2026-12').toISOString()).toBe('2026-12-01T00:00:00.000Z')
})

it('has a series for each column, or for each name of one, whose rows are added up', () => {
  expect(read(bars([{ month: 'b', sales: 1, refunds: 2 }, { month: 'a', sales: 3 }], { y: ['sales', 'refunds'] }))).toEqual([['b', { sales: 1, refunds: 2 }], ['a', { sales: 3 }]])
  expect(read(bars(SALES, { color: 'shop' }))).toEqual([['2026-01', { Rennes: 5, Brest: 4 }], ['2026-02', { Rennes: 6 }]])
  /* Without one, each row is drawn */
  expect(read(bars(SALES))).toHaveLength(5)
})

it('gives a name the same colour whatever the order of the rows', () => {
  const colorsOf = (rows: Row[]) => comparedOf(bars(rows, { color: 'shop' }), false).series.map(({ name, color }) => [name, color])
  expect(colorsOf(SALES)).toEqual([['Brest', colors[0]], ['Rennes', colors[1]]])
  expect(colorsOf(SALES.toReversed())).toEqual(colorsOf(SALES))
})

it('has the colour that is asked for when there is one', () => {
  expect(comparedOf(bars(SALES, { shades: 'GREEN' }), false).series).toEqual([{ name: 'sales', color: hueOf('GREEN', false) }])
})

it('puts those that have no colour left together, and draws their lines one by one', () => {
  const { series, places } = comparedOf(bars(shops(12), { color: 'shop' }), false)
  expect(series.map(({ name }) => name)).toEqual(['shop 6', 'shop 7', 'shop 8', 'shop 9', 'shop 10', 'shop 11', 'shop 12', 'Others'])
  expect([series.at(-1)!.color, places[0]!.values.get(series.at(-1)!)]).toEqual([others, 15])

  const apart = comparedOf(lines(shops(12), { color: 'shop' }), false).series
  expect([apart.length, apart.filter(({ isOther }) => isOther).length]).toEqual([12, 5])
  expect(comparedOf(bars(shops(8), { color: 'shop' }), false).series.map(({ color }) => color)).toEqual(colors)
  expect(comparedOf(lines(shops(30), { color: 'shop', apart: true }), false)).toMatchObject({ series: { length: 24 }, left: 6 })
})

it('tells the part of a place, or of all of them when each has one number', () => {
  const shares = (chart: Bars) => sharesOf(comparedOf(chart, false).places).map(({ values }) => [...values.values()])
  expect(shares(bars([{ sales: 1, refunds: 3 }, { sales: 5, refunds: 5 }, { sales: 0, refunds: 0 }], { y: ['sales', 'refunds'] }))).toEqual([[25, 75], [50, 50], [0, 0]])
  expect(shares(bars([{ sales: 1 }, { sales: 3 }, {}]))).toEqual([[25], [75], []])
})
