import { expect, it } from 'vitest'
import type { Placed } from '@/components/chart/layouts'
import { dotOf, linesOf, namesThatFit, viewOf, type View } from '@/components/chart/lines'
import { radiusOf, widthOf, type Strand, type Thing, type Tie } from '@/components/chart/network'
import type { Layout } from '@/domain/chart'

const NONE = { x: 0, y: 0, k: 1 }
const thing = (id: string, x: number, y: number, links = 1): Thing => ({ id, name: id, links, image: null, x, y })
const FORTH: Strand = { rows: [], isForth: true, isBack: false }
const tie = (from: Thing, to: Thing, ...strands: Strand[]): Tie => ({ from, to, strands: strands.length ? strands : [FORTH], bends: [] })
const placed = (things: Thing[], ties: Tie[] = [], layout: Layout = 'FREE'): Placed => ({ things, ties, layout, rings: [], room: Infinity })
/* No dot is close to another */
const [FREE, LEVELS] = [{ layout: 'FREE', room: Infinity }, { layout: 'LEVELS', room: Infinity }] as const
const numbers = (path: string) => path.match(/-?[\d.]+/g)!.map(Number)

it('shows all of it, and a thing that is alone', () => {
  for (const layout of ['FREE', 'LEVELS', 'CIRCLES'] as const) {
    const view = viewOf(placed([thing('a', -500, -100), thing('b', 700, 300)], [], layout), 800, 400)
    for (const { x, y } of [{ x: -500, y: -100 }, { x: 700, y: 300 }]) {
      expect(view.x + view.k * x).toBeGreaterThanOrEqual(0)
      expect(view.x + view.k * x).toBeLessThanOrEqual(800)
      expect(view.y + view.k * y).toBeGreaterThanOrEqual(0)
      expect(view.y + view.k * y).toBeLessThanOrEqual(400)
    }
  }
  expect(viewOf(placed([thing('a', 10, 10)]), 800, 400)).toEqual({ x: 380, y: 180, k: 2 })
  const [a, b] = [thing('a', 0, 0), thing('b', 100, 0)]
  const above = viewOf(placed([a, b], [{ ...tie(a, b), bends: [{ x: 50, y: -900 }] }], 'LEVELS'), 800, 400)
  expect(above.y + above.k * -900).toBeGreaterThanOrEqual(0)
})

it('writes the names that have room, those with the most links first', () => {
  const fits = (things: Thing[], view: View, frame: number, ties: Tie[] = []) => namesThatFit(placed(things, ties), view, frame)
  expect([...fits([thing('left of the second', 200, 0), thing('the second one', 260, 0, 9)], NONE, 400)]).toEqual([['the second one', 'right'], ['left of the second', 'left']])
  /* Someone who looks closer has room for all of them */
  const close = Array.from({ length: 7 }, (_, index) => thing(`this is number ${index}`, 0, 5 * index))
  expect(fits(close, { x: 200, y: 0, k: 1 }, 400).size).toBeLessThan(7)
  expect(fits(close, { x: 200, y: 0, k: 8 }, 400).size).toBe(7)
  /* One at the edge goes inside, and none does without room there */
  expect([...fits([thing('at the edge', 390, 0), thing('close to it', 10, 0)], NONE, 400).values()]).toEqual(['left', 'right'])
  expect(fits([thing('too long for it', 30, 0)], NONE, 60).size).toBe(0)
})

it('writes a name where there is no link', () => {
  const [one, two, high, low, middle] = [thing('one', 100, 100), thing('two', 300, 100), thing('high', 200, 0), thing('low', 200, 200), thing('middle', 200, 100, 3)]
  const sides = (things: Thing[], ties: Tie[], layout?: Layout) => Object.fromEntries(namesThatFit(placed(things, ties, layout), NONE, 400))
  expect(sides([one, two], [tie(one, two)])).toEqual({ one: 'left', two: 'right' })
  expect(sides([one, two, high, low, middle], [tie(one, middle), tie(middle, two), tie(high, middle)])).toMatchObject({ middle: 'below' })
  /* Links leave from the end of the name there */
  expect(sides([one, two], [tie(one, two)], 'LEVELS')).toEqual({ one: 'right', two: 'right' })
})

it('has a line between two dots, with an arrow where it leads', () => {
  const [a, b] = [thing('a', 0, 0), thing('b', 100, 0)]
  const r = radiusOf(a)
  const [line] = linesOf(tie(a, b), FREE, NONE, new Map())
  expect(numbers(line!.path)).toEqual([r + 2, 0, 100 - r - 2 - 7, 0])
  expect(line!.arrows.match(/M/g)).toHaveLength(1)
  expect(linesOf(tie(a, b, { ...FORTH, isBack: true }), FREE, NONE, new Map())[0]!.arrows.match(/M/g)).toHaveLength(2)
  expect(linesOf(tie(a, thing('b', 5, 0)), FREE, NONE, new Map())).toEqual([])
})

it('has the lines of two things side by side', () => {
  const [a, b] = [thing('a', 0, 0), thing('b', 100, 0)]
  for (const layout of ['FREE', 'LEVELS'] as const)
    expect(linesOf(tie(a, b, FORTH, FORTH, FORTH), { layout, room: Infinity }, NONE, new Map()).map(({ path }) => numbers(path)[1])).toEqual([-5, 0, 5])
})

it('starts after the name in the levels, and goes back to the end of one', () => {
  const [a, b] = [thing('a name', 0, 0), thing('b', 200, 50)]
  const names = new Map([['a name', 'right'], ['b', 'right']] as const)
  const [forth] = linesOf(tie(a, b), LEVELS, NONE, names)
  expect(numbers(forth!.path)[0]).toBeGreaterThan(radiusOf(a) + widthOf(a))
  expect(numbers(forth!.path).at(-2)).toBeLessThan(200 - radiusOf(b))
  const [back] = linesOf(tie(b, a), LEVELS, NONE, names)
  expect(numbers(back!.arrows)[0]).toBeGreaterThan(radiusOf(a) + widthOf(a))
  /* A name that is longer than the way there would have it go backwards */
  expect(numbers(linesOf(tie(a, thing('b', 40, 50)), LEVELS, NONE, names)[0]!.path)[0]).toBeLessThanOrEqual(40)
})

it('has smaller dots when they would be over one another', () => {
  const dot = thing('a', 0, 0, 9)
  const sizes = (room: number, ...scales: number[]) => scales.map(k => dotOf(dot, { room }, { ...NONE, k }) / radiusOf(dot))
  expect(sizes(1, 2, 1, .5)).toEqual([1, 1, .5])
  expect(sizes(2, .5, .25)).toEqual([1, .5])
  /* One can still be seen, and pointed at */
  expect(dotOf(dot, { room: 1 }, { ...NONE, k: .01 })).toBe(3.5)
})
