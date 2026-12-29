import { expect, it } from 'vitest'
import { coloringOf, inkOn, paletteOf } from '@/components/chart/colors'
import type { Points, Row, Shades } from '@/domain/chart'

const { series, shades: { BLUE: shades }, others } = paletteOf(false)
const points = (rows: Row[], color: string | null, shades: Shades = 'BLUE'): Points => ({ type: 'points', about: { title: null, tooltip: null, unit: null }, x: 'x', y: 'y', color, shades, size: null, rows: { shown: rows, total: rows.length } })

it('has one colour without a column', () => {
  const { of, key } = coloringOf(points([{}], null), false)
  expect([of({}), key]).toEqual([series[0], null])
})

it('has shades for a number', () => {
  const { of, key } = coloringOf(points([{ n: 0 }, { n: 10 }, {}], 'n'), false)
  expect([of({ n: 0 }), of({ n: 10 }), of({})]).toEqual([shades[0], shades.at(-1), others])
  expect(key).toMatchObject({ type: 'shades', from: 0, to: 10 })
  expect(coloringOf(points([{ n: 5 }], 'n'), false).of({ n: 5 })).toBe(shades[0])
})

it('follows the logarithm of a number, where 0 is as pale as the lowest one', () => {
  const { of, key } = coloringOf({ ...points([{ n: 0 }, { n: 1 }, { n: 10 }, { n: 100 }], 'n'), scale: 'LOG' }, false)
  expect([of({ n: 0 }), of({ n: 1 }), of({ n: 100 })]).toEqual([shades[0], shades[0], shades.at(-1)])
  expect(shades.indexOf(of({ n: 10 }))).toBe(Math.round((shades.length - 1) / 2))
  expect(key).toMatchObject({ from: 1, to: 100, isLog: true })
  /* There is nothing to follow */
  expect(coloringOf({ ...points([{ n: 0 }], 'n'), scale: 'LOG' }, false).key).toMatchObject({ from: 0, to: 0 })
})

it('has the shades that are asked for, and as many in each', () => {
  for (const isDark of [false, true]) {
    const { series, shades } = paletteOf(isDark)
    expect(new Set(Object.values(shades).map(({ length }) => length)).size).toBe(1)
    expect(coloringOf(points([{ n: 0 }, { n: 1 }], 'n', 'RED'), isDark).of({ n: 1 })).toBe(shades.RED.at(-1))
    expect(coloringOf(points([{}], null, 'ORANGE'), isDark).of({})).toBe(series[1])
  }
})

it('has a colour for the three most frequent names, whatever the order of the rows', () => {
  const rows = ['c', 'a', 'b', 'c', 'a', 'b', 'd'].map(kind => ({ kind }))
  const { of, key } = coloringOf(points(rows, 'kind'), false)
  expect(key).toEqual({ type: 'names', names: [{ name: 'a', color: series[0] }, { name: 'b', color: series[1] }, { name: 'c', color: series[2] }, { name: 'Others', color: others }] })
  expect(of({ kind: 'd' })).toBe(others)
  expect(coloringOf(points(rows.toReversed(), 'kind'), false).key).toEqual(key)
})

it('writes in dark over a light colour', () => {
  expect([inkOn('#cce3fd'), inkOn('#0e3d7e'), inkOn('#257de0')]).toEqual(['#14171b', '#ffffff', '#ffffff'])
})
