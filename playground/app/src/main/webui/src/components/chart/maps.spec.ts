import { expect, it } from 'vitest'
import { areasIn, curveOf, drawnOf, examplesOf, unrolled, type Mark } from '@/components/chart/maps'
import type { Areas, Bubbles, Hexagons, Paths, Row, Routes } from '@/domain/chart'

const about = { title: null, tooltip: null, unit: null }
const rows = (...shown: Row[]) => ({ shown, total: shown.length })
const only = <T extends Mark['type']>(type: T, marks: Mark[]) => marks.filter((mark): mark is Mark & { type: T } => mark.type === type)

it('has circles whose surface follows the number, the small ones over the large ones', () => {
  const chart: Bubbles = { type: 'bubbles', about, latitude: 'lat', longitude: 'lon', size: 'people', name: '{city}', color: null, shades: 'BLUE', rows: rows({ city: 'small', lat: 1, lon: 2, people: 25 }, { city: 'large', lat: 3, lon: 4, people: 100 }) }
  const { marks, sizes, key } = drawnOf(chart, false, [])
  const [large, small] = only('circle', marks)
  expect([large!.name, small!.name]).toEqual(['large', 'small'])
  expect(large!.radius / small!.radius).toBeCloseTo(2)
  expect(large!.told([0, 0])).toMatchObject({ name: 'large', values: [{ value: '100', what: 'people' }] })
  expect([sizes!.of.map(({ value }) => value), key]).toEqual([[10, 20, 100], null])
  expect(sizes!.of.at(-1)!.size).toBe(large!.radius)
})

it('tells the sizes with round numbers', () => {
  expect([examplesOf(2_345_678, [10, 3]), examplesOf(7, [10, 3]), examplesOf(0.3, [10, 3]), examplesOf(1900, [5, 2])]).toEqual([[200_000, 500_000, 2_000_000], [0.5, 1, 5], [0.02, 0.05, 0.2], [200, 500, 1000]])
})

it('has hexagons that are as high as they should be wherever they are', () => {
  const chart: Hexagons = { type: 'hexagons', about, color: 'rows', width: 2, scale: 'LINEAR', shades: 'BLUE', rows: rows({ latitude: 0, longitude: 0, rows: 3 }, { latitude: 60, longitude: 10, rows: 1 }) }
  const [equator, north] = only('area', drawnOf(chart, false, []).marks).map(({ shape }) => shape[0]![0]!)
  const extent = (ring: [number, number][], axis: 0 | 1) => Math.max(...ring.map(at => at[axis])) - Math.min(...ring.map(at => at[axis]))
  expect([extent(equator!, 1), extent(north!, 1)].map(width => +width.toFixed(6))).toEqual([2, 2])
  /* A degree of latitude is twice as high on the map at 60 degrees */
  expect(extent(equator!, 0) / extent(north!, 0)).toBeCloseTo(2, 1)
})

const AREAS = areasIn({ grid: 0.5, areas: [
  { code: '35', name: 'Ille-et-Vilaine', shape: [[[-4, 96, 2, 0, 0, 2, -2, -2]]] },
  { code: '29', name: 'Finistère', shape: [[[-9, 96, 1, 0, 0, 1, -1, -1]]] },
  { code: '974', name: 'La Réunion', shape: [[[111, -42, 1, 0, 0, 1, -1, -1]]] },
] })

it('reads the steps of the borders', () => {
  expect(AREAS[0]!.shape).toEqual([[[[48, -2], [48, -1], [49, -1], [48, -2]]]])
})

it('has all the areas, and those without a row have no shade', () => {
  const chart: Areas = { type: 'areas', about, borders: 'FRENCH_DEPARTMENTS', area: 'dep', codes: { 'ille et vilaine': '35', 974: '974' }, unknown: [], color: 'price', scale: 'LINEAR', shades: 'BLUE', rows: rows({ dep: 'ille et vilaine', price: 1.7 }, { dep: 974, price: 1.9 }) }
  const { marks, reach } = drawnOf(chart, false, AREAS)
  expect(only('area', marks).map(({ isEmpty }) => isEmpty)).toEqual([false, true, false])
  expect(marks.map(mark => mark.told([0, 0])).map(({ name, rows }) => `${name}: ${rows.length}`)).toEqual(['Ille-et-Vilaine: 1', 'Finistère: 0', 'La Réunion: 1'])
  /* The islands are further, unless there is nothing else */
  expect(reach.every(([latitude]) => latitude > 40)).toBe(true)
  expect(drawnOf({ ...chart, rows: rows({ dep: 974, price: 1.9 }) }, false, AREAS).reach.every(([latitude]) => latitude < 0)).toBe(true)
})

it('goes the short way round the world', () => {
  expect(unrolled([[0, 170], [1, -170], [2, -160], [3, 175]])).toEqual([[0, 170], [1, 190], [2, 200], [3, 175]])
  const { positions } = curveOf([35, 140], [37, -122])
  expect([positions[0]![1], positions.at(-1)![1]]).toEqual([140, 238])
})

it('bends a link to its left, with its arrow along the end', () => {
  const [there, back] = [curveOf([0, 0], [0, 10]), curveOf([0, 10], [0, 0])]
  expect(there.positions[30]![0]).toBeGreaterThan(0.5)
  expect(back.positions[30]![0]).toBeLessThan(-0.5)
  /* Down to the right on the page, then up to the left */
  expect(there.angle).toBeGreaterThan(0)
  expect(there.angle).toBeLessThan(90)
  expect(back.angle).toBeLessThan(-90)
  expect(curveOf([1, 2], [1, 2]).angle).toBeNull()
})

it('has links as wide as their number, or all the same', () => {
  const chart: Routes = { type: 'routes', about, fromLatitude: 'a', fromLongitude: 'b', toLatitude: 'c', toLongitude: 'd', fromName: 'from', toName: 'to', size: 'n', color: null, shades: 'BLUE', rows: rows({ from: 'Paris', to: 'Nice', a: 49, b: 2, c: 43, d: 7, n: 50 }, { from: 'Paris', a: 49, b: 2, c: 40, d: -73, n: 100 }) }
  const [wide, thin] = only('line', drawnOf(chart, false, []).marks)
  expect(wide!.width / thin!.width).toBe(2)
  expect([wide!.told([0, 0]).name, thin!.told([0, 0]).name]).toEqual(['Paris', 'Paris → Nice'])
  expect(new Set(only('line', drawnOf({ ...chart, size: null }, false, []).marks).map(({ width }) => width)).size).toBe(1)
})

it('has a path for each name, which tells the nearest row', () => {
  const chart: Paths = { type: 'paths', about, latitude: 'lat', longitude: 'lon', color: 'bus', shades: 'BLUE', rows: rows({ bus: 12, lat: 48, lon: -2 }, { bus: 7, lat: 10, lon: 10 }, { bus: 12, lat: 49, lon: -1 }) }
  const { marks, key } = drawnOf(chart, false, [])
  expect(key).toMatchObject({ type: 'names', names: [{ name: '12' }, { name: '7' }] })
  const twelve = only('line', marks).find(({ positions }) => positions.length === 2)!
  expect(twelve.positions).toEqual([[48, -2], [49, -1]])
  expect(twelve.told([48.9, -1.2])).toMatchObject({ name: '12', rows: [{ lat: 49 }] })
  expect(drawnOf({ ...chart, color: null }, false, []).marks).toHaveLength(1)
})
