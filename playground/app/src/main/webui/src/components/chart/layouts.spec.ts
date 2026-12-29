import { expect, it } from 'vitest'
import { FLATNESS, place } from '@/components/chart/layouts'
import { radiusOf, widthOf, type Network, type Thing } from '@/components/chart/network'
import type { Layout } from '@/domain/chart'

/** @param links the ends of each, as in `a>b` */
function network(...links: string[]): Network {
  const things = new Map<string, Thing>()
  const thing = (id: string) => things.get(id) ?? things.set(id, { id, name: id, links: 1, image: null, x: NaN, y: NaN }).get(id)!
  const ties = links.map(link => link.split('>')).map(([from, to]) => ({ from: thing(from!), to: thing(to!), strands: [{ rows: [], isForth: true, isBack: false }], bends: [] }))
  return { things: [...things.values()], ties }
}
/* It has a loop, and something apart */
const LINKS = ['a>b', 'a>c', 'b>d', 'c>d', 'd>a', 'd>e', 'x>y']
const far = (one: Thing, other: Thing) => Math.hypot(one.x - other.x, one.y - other.y)
const by = ({ things }: Network, id: string) => things.find(thing => thing.id === id)!

it.each<Layout>(['FREE', 'LEVELS', 'CIRCLES'])('places the same network in the same way, without two things at one place: %s', layout => {
  const [one, other] = [place(network(...LINKS), layout), place(network(...LINKS), layout)]
  expect(one).toEqual(other)
  for (const [index, { x, y }] of one.things.entries())
    for (const next of one.things.slice(index + 1))
      expect(Math.hypot(x - next.x, y - next.y)).toBeGreaterThan(15)
})

it('has links go from left to right, with a line for each name', () => {
  const placed = place(network('a long name>b', 'a long name>c', 'b>d', 'a long name>d'), 'LEVELS')
  const [a, b, c, d] = ['a long name', 'b', 'c', 'd'].map(id => by(placed, id))
  expect(b!.x).toBeGreaterThan(a!.x + widthOf(a!))
  expect(d!.x).toBeGreaterThan(b!.x)
  expect([c!.x, Math.abs(b!.y - c!.y) >= 20]).toEqual([b!.x, true])
  /* The long one goes straight through the level of b and c, away from both, and the others have no need to */
  const [entry, exit] = placed.ties[3]!.bends
  expect(placed.ties.map(({ bends }) => bends.length)).toEqual([0, 0, 0, 2])
  expect([entry!.y, entry!.x < b!.x, exit!.x > b!.x + widthOf(b!)]).toEqual([exit!.y, true, true])
  for (const { y } of [b!, c!])
    expect(Math.abs(entry!.y - y)).toBeGreaterThan(radiusOf(b!))
})

it('has room for the names when there are many levels to one side', () => {
  const { things } = place(network(...Array.from({ length: 60 }, (_, index) => `a>thing number ${index}`)), 'LEVELS', { shape: 2 })
  const [columns, rows] = [things.map(({ x }) => x), things.map(({ y }) => y)]
  expect((Math.max(...columns) - Math.min(...columns)) / (Math.max(...rows) - Math.min(...rows))).toBeCloseTo(2, 0)
})

it('has any text as an id', () => {
  const placed = place(network('__proto__>constructor', 'constructor>'), 'LEVELS')
  expect(placed.things.every(({ x, y }) => Number.isFinite(x) && Number.isFinite(y))).toBe(true)
})

it('goes around the one that is the closest to the others, or that is chosen', () => {
  const away = (placed: Network, id: string) => Math.round(Math.hypot(by(placed, id).x / FLATNESS, by(placed, id).y))
  const placed = place(network('a>b', 'b>c', 'c>d', 'd>e', 'x>y'), 'CIRCLES')
  const [ring] = placed.rings
  expect(placed.rings).toEqual([ring, 2 * ring!])
  /* What has no link to it is outside */
  expect(['c', 'b', 'd', 'a', 'e', 'x', 'y'].map(id => away(placed, id) / ring!)).toEqual([0, 1, 1, 2, 2, 3, 3])
  expect(away(place(placed, 'CIRCLES', { middle: 'a' }), 'a')).toBe(0)
  /* It may not be there any more */
  expect(away(place(placed, 'CIRCLES', { middle: 'gone' }), 'c')).toBe(0)
})

it('tells how much room the dots have, whatever the layout and however many there are', () => {
  const many = Array.from({ length: 80 }, (_, index) => `a>${index}`).concat(Array.from({ length: 40 }, (_, index) => `${index}>under ${index}`))
  for (const layout of ['FREE', 'LEVELS', 'CIRCLES'] as const) {
    const { things, room } = place(network(...many), layout)
    expect(room).toBeGreaterThan(.8)
    const touching = things.filter(one => things.some(other => one !== other && far(one, other) < .99 * room * (radiusOf(one) + radiusOf(other) + 1)))
    expect(touching.length / things.length).toBeLessThanOrEqual(.1)
  }
})

it('keeps about the same places when some of it goes', () => {
  const all = place(network(...LINKS), 'FREE')
  const before = new Map(all.things.map(({ id, x, y }) => [id, { x, y }]))
  const { things } = place(network(...LINKS.filter(link => link !== 'd>e')), 'FREE', { before })
  for (const { id, x, y } of things)
    expect(Math.hypot(x - before.get(id)!.x, y - before.get(id)!.y)).toBeLessThan(60)
})

it('has nothing to place', () => {
  for (const layout of ['FREE', 'LEVELS', 'CIRCLES'] as const)
    expect(place({ things: [], ties: [] }, layout).things).toEqual([])
})
