import type * as Plot from '@observablehq/plot'
import { expect, it } from 'vitest'
import { barsOf, isTall, keyOf, plotOf, pointedAt, type Plotted } from '@/components/chart/plot'
import type { Bars, Row } from '@/domain/chart'

const room = { width: 800, height: 300, isDark: false }
const about = { title: null, tooltip: null, unit: null }
const plain: Pick<Bars, 'color' | 'stacked' | 'apart' | 'levels' | 'shades'> = { color: null, stacked: false, apart: false, levels: [], shades: 'BLUE' }
const bars = (shown: Row[], more = {}): Plotted => ({ ...plain, type: 'bars', about, x: 'x', y: ['n'], share: false, rows: { shown, total: shown.length }, ...more })
const lines = (shown: Row[], more = {}): Plotted => ({ ...plain, type: 'lines', about, x: 'x', y: ['a', 'b'], rows: { shown, total: shown.length }, ...more })
const ticks = (plot: Element, axis: string) => [...plot.querySelectorAll(`[aria-label="${axis}-axis tick label"] text`)].map(text => text.textContent)
const count = (plot: Element, mark: string) => plot.querySelectorAll(`[aria-label="${mark}"] > *`).length
const SALES = [{ x: '2026-01', shop: 'Rennes', n: 5 }, { x: '2026-01', shop: 'Brest', n: 3 }, { x: '2026-02', shop: 'Rennes', n: 6 }]

/** What shows when someone points there. */
function told(chart: Plotted, x: number, y: number) {
  const plot = plotOf(chart, room)
  plot.dispatchEvent(new MouseEvent('pointermove', { clientX: x, clientY: y }))
  return pointedAt(plot)
}

it('has shares up to 100 %, whatever their parts add up to', () => {
  const shown = [1, 1, 9].flatMap((n, index) => ['a', 'b'].map(x => ({ x, shop: `${index}`, n })))
  const over = (x: string) => plotOf(bars(shown.map(row => ({ ...row, day: row.x === 'a' ? '2026-01' : '2026-02' })), { x, color: 'shop', stacked: true, share: true }), room) as ReturnType<typeof Plot.plot>
  expect([over('x').scale('x')?.domain, over('day').scale('y')?.domain]).toEqual([[0, 100], [0, 100]])
})

it('puts bars side by side, or on top of each other with those under zero apart', () => {
  const series = [{ name: 'a', color: 'red' }, { name: 'b', color: 'blue' }, { name: 'c', color: 'green' }]
  const [a, b, c] = series as [typeof series[0], typeof series[0], typeof series[0]]
  const places = [{ values: new Map([[a, 1], [b, -2], [c, 3]]) }, { values: new Map([[b, 5]]) }]
  const beside = barsOf(places, series, false, 60)
  expect(beside.map(bar => [bar.at, bar.from, bar.to])).toEqual([[0, 0, 1], [0, 0, -2], [0, 0, 3], [1, 0, 5]])
  expect(beside[0]!.end).toBeCloseTo(beside[1]!.start)
  expect(beside[1]!.start + beside[1]!.end).toBeCloseTo(0)
  expect(barsOf(places, series, true, 60).map(bar => [bar.from, bar.to])).toEqual([[0, 1], [0, -2], [1, 4], [0, 5]])
})

it('has names that go down in the order of the table, twice if they are there twice', () => {
  const chart = bars([{ x: 'Rennes', n: 3 }, { x: 'Brest', n: 1 }, { x: 'Rennes', n: 2 }])
  expect(isTall(chart)).toBe(true)
  expect(ticks(plotOf(chart, room), 'y')).toEqual(['Rennes', 'Brest', 'Rennes'])
})

it('has time that goes forward, whatever the order of the table', () => {
  const chart = bars([{ x: '2026-03', n: 3 }, { x: '2026-01', n: 1 }, { x: '2026-02' }])
  expect(isTall(chart)).toBe(false)
  expect(ticks(plotOf(chart, room), 'x')).toEqual(['2026-01', '2026-02', '2026-03'])
})

it('tells fewer names along when they have no room, or shortens them', () => {
  const chart = bars(Array.from({ length: 200 }, (_, index) => ({ x: `2026-01-01T00:${String(index % 60).padStart(2, '0')}`, n: index })))
  expect(ticks(plotOf(chart, room), 'x').length).toBeLessThan(8)
  const names = Array.from({ length: 8 }, (_, index) => ({ x: `A step with a long name ${index}`, a: index }))
  expect(ticks(plotOf(lines(names), room), 'x')).toEqual(Array(8).fill('A step wi…'))
})

it('draws a line for each column, and a dot for each row', () => {
  const rows = { shown: [{ x: '2026-02', a: 1, b: 2 }, { x: '2026-01', a: 2, b: 1 }], total: 2 }
  expect(count(plotOf(lines(rows.shown), room), 'line')).toBe(2)
  const dots = plotOf({ type: 'points', about, x: 'a', y: 'a', color: 'x', shades: 'BLUE', size: null, rows }, room)
  expect(dots.querySelectorAll('[aria-label="dot"] circle')).toHaveLength(2)
})

it('has whole numbers along when there are only such ones, and years as they are written', () => {
  const years = Array.from({ length: 3 }, (_, index) => ({ x: 2023 + index, a: index }))
  expect(ticks(plotOf(lines(years, { y: ['a'] }), { ...room, width: 1600 }), 'x')).toEqual(['2023', '2024', '2025'])
})

it('draws a dot where a value has no line to it', () => {
  expect(count(plotOf(lines([{ x: 1, a: 1 }, { x: 2 }, { x: 3, a: 3 }, { x: 4, a: 4 }], { y: ['a'] }), room), 'dot')).toBe(1)
})

it('stacks areas, and lets the line of a name go on where it has no row', () => {
  const long = { y: ['n'], color: 'shop' }
  expect(count(plotOf(lines(SALES, { ...long, stacked: true }), room), 'area')).toBe(2)
  const gap = [...SALES, { x: '2026-03', shop: 'Brest', n: 4 }]
  expect([...plotOf(lines(gap, long), room).querySelectorAll('[aria-label="line"] path')].map(path => path.getAttribute('d')!.match(/M/g)!.length)).toEqual([1, 1])
})

it('names the colours when there are several, and the axis when there is one', () => {
  expect(keyOf(bars(SALES, { color: 'shop' }), false)).toMatchObject({ type: 'names', names: [{ name: 'Brest' }, { name: 'Rennes' }] })
  expect(keyOf(bars(SALES), false)).toBeNull()
  expect(keyOf(bars(SALES, { color: 'shop', apart: true }), false)).toBeNull()
  expect(plotOf(bars(SALES, { about: { ...about, unit: '€' } }), room).textContent).toContain('n (€)')
})

it('has the numbers of a small chart only, on the scale of all of those of the column', () => {
  const chart = lines([...SALES, { x: '2026-02', shop: 'Brest', n: 400 }], { y: ['n'], color: 'shop', apart: true })
  const plot = plotOf(chart, room, 1)
  expect(count(plot, 'line')).toBe(1)
  expect(ticks(plot, 'y').at(-1)).toBe('400')
  plot.dispatchEvent(new MouseEvent('pointermove', { clientX: 790, clientY: 100 }))
  expect(pointedAt(plot)).toMatchObject({ name: '2026-02', rows: [{ shop: 'Rennes' }], values: [{ what: 'Rennes', value: '6' }] })
})

it('writes the numbers at the end of the bars of a small chart too', () => {
  const plot = plotOf(bars([{ x: 'Rennes', people: 230890, wind: 12.5 }, { x: 'Brest', people: 139602, wind: 31 }], { y: ['people', 'wind'], apart: true }), room, 1)
  expect([...plot.querySelectorAll('[aria-label="text"] text')].map(text => text.textContent)).toEqual(['12.5', '31.0'])
})

it('tells all that is at the place that is pointed at', () => {
  expect(told(bars(SALES, { color: 'shop', about: { ...about, unit: '€' } }), 200, 100)).toMatchObject({ name: '2026-01', rows: SALES.slice(0, 2), values: [{ what: 'Brest', value: '3 €' }, { what: 'Rennes', value: '5 €' }] })
  expect(told(bars(SALES, { color: 'shop', stacked: true, share: true }), 200, 100)!.values).toMatchObject([{ value: '37.5 % (3)' }, { value: '62.5 % (5)' }])
})

it('has one bar for each name when the colour only tells something about it', () => {
  const plot = plotOf(bars([{ x: 'Rennes', country: 'fr', n: 3 }, { x: 'Leeds', country: 'uk', n: 1 }], { color: 'country' }), room)
  const [one, other] = [...plot.querySelectorAll('[aria-label="rect"] > *')].map(bar => bar.getAttribute('d')!.match(/^M[\d.]+,([\d.]+)/)![1])
  expect(Number(other) - Number(one)).toBeCloseTo(32)
  expect([...plot.querySelectorAll('[aria-label="text"] text')].map(text => text.textContent)).toEqual(['3', '1'])
})

it('draws a line across for each level, which is always in view', () => {
  const plot = plotOf(bars(SALES, { levels: [{ at: 40, name: 'target' }, { at: 2, name: null }], about: { ...about, unit: '€' } }), room)
  expect(plot.textContent).toContain('target 40 €')
  expect(ticks(plot, 'y')).toContain('40')
  expect(plotOf(bars([{ x: 'Rennes', n: 3 }], { levels: [{ at: 40, name: 'target' }] }), room).textContent).toContain('target 40')
})

it('has a cell where two values meet, with its number when there is room', () => {
  const shown = [{ day: 'Mon', hour: 10, n: 4 }, { day: 'Mon', hour: 9, n: 2.5 }, { day: 'Tue', hour: 9, n: 1 }]
  const chart: Plotted = { type: 'cells', about, x: 'hour', y: 'day', color: 'n', shades: 'BLUE', rows: { shown, total: 3 } }
  const plot = plotOf(chart, room)
  expect([count(plot, 'rect'), ticks(plot, 'x'), ticks(plot, 'y')]).toEqual([3, ['9', '10'], ['Mon', 'Tue']])
  expect([...plot.querySelectorAll('[aria-label="text"] text')].map(text => text.textContent)).toEqual(['4.0', '2.5', '1.0'])
  expect(plotOf(chart, { ...room, width: 100 }).querySelector('[aria-label="text"]')).toBeNull()
  expect(isTall(chart)).toBe(true)
  /* As a file has them */
  expect(ticks(plotOf({ ...chart, rows: { shown: shown.map(row => ({ ...row, hour: String(row.hour) })), total: 3 } }, room), 'x')).toEqual(['9', '10'])
  expect(told(chart, 100, 20)).toMatchObject({ name: 'Mon, 9', values: [{ value: '2.5', what: 'n' }] })
})

it('draws how numbers are spread', () => {
  const ranges = [{ from: 4, to: 4.5, rows: 12 }, { from: 4.5, to: 5, rows: 1 }]
  const histogram: Plotted = { type: 'ranges', about: { ...about, unit: 'km' }, x: 'depth', shades: 'RED', rows: { shown: ranges, total: 13 } }
  expect(count(plotOf(histogram, room), 'rect')).toBe(2)
  expect(told(histogram, 700, 100)).toMatchObject({ name: '4.5 km to less than 5.0 km', values: [{ value: '1', what: 'row' }] })

  const box = { 'name': 'Rennes', 'rows': 5, 'lowest': 1, 'quarter': 2, 'median': 3, 'three quarters': 4, 'highest': 10 }
  const boxes: Plotted = { type: 'boxes', about, x: 'wait', by: 'shop', shades: 'BLUE', rows: { shown: [box], total: 5 } }
  expect(count(plotOf(boxes, room), 'rect')).toBe(1)
  expect(told(boxes, 400, 30)!.values.map(({ value, what }) => `${value} ${what}`)).toEqual(['10 highest', '4 three quarters', '3 median', '2 quarter', '1 lowest', '5 rows'])
})

it('draws as many rows as the server lets through', () => {
  const rows = (rowOf: (index: number) => Row) => Array.from({ length: 5000 }, (_, index) => rowOf(index))
  const names = lines(rows(index => ({ x: index, shop: `shop ${index}`, n: index })), { y: ['n'], color: 'shop' })
  const days = lines(rows(index => ({ x: index % 625, shop: `shop ${index % 8}`, n: index })), { y: ['n'], color: 'shop' })
  expect(count(plotOf(days, room), 'line')).toBe(8)
  for (const chart of [names, { ...names, apart: true } as Plotted, bars(rows(index => ({ x: `n${index % 200}`, shop: `shop ${index}`, n: index })), { color: 'shop', stacked: true })])
    expect(plotOf(chart, room, 'apart' in chart && chart.apart ? 0 : undefined).textContent).toBeTruthy()
})
