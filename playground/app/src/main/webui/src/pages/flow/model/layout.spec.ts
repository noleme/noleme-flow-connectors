import { describe, expect, it } from 'vitest'
import { arrange, settle, type Tie } from '@/pages/flow/model/layout'

/* A row is 72 high */
const BOX = { width: 100, height: 50, first: 20 }
/** As `a > b`, or `a > b 40` for a port of b that is further down. */
const place = (names: string, ...links: string[]) => arrange(names.split(' '), links.map((link): Tie => {
  const [from, , to, into] = link.split(' ')
  return { from: from!, to: to!, out: 20, into: Number(into ?? 20) }
}), () => BOX)
const column = (places: Map<string, { x: number; y: number }>, ...names: string[]) => [...names].sort((a, b) => places.get(a)!.y - places.get(b)!.y).join(' ')

describe('arrange', () => {
  it('puts each step after those before it', () => {
    const places = place('c b a', 'b > c', 'a > b')
    expect(['a', 'b', 'c'].map(name => places.get(name))).toEqual([{ x: 0, y: 0 }, { x: 164, y: 0 }, { x: 328, y: 0 }])
  })

  it('puts a second start next to what it is for', () => {
    const places = place('a b rates c', 'a > b', 'b > c', 'rates > c 40')
    expect(places.get('rates')!.x).toBe(places.get('b')!.x)
  })

  it('orders steps by what follows them, and not only by what they follow', () => {
    const places = place('a b c d', 'a > d', 'b > c')
    expect([column(places, 'a', 'b'), column(places, 'c', 'd')]).toEqual(['a b', 'd c'])
    expect(places.get('a')!.y).toBe(places.get('d')!.y)
  })

  it('orders steps as the inputs that they go to', () => {
    expect(column(place('a b join', 'a > join 40', 'b > join 20'), 'a', 'b')).toBe('b a')
  })

  it('finds an order without crossings that one try misses', () => {
    /* Two trees, whose leaves are written in turn */
    const places = place('p q a b c d e f', 'p > a', 'q > b', 'p > c', 'q > d', 'a > e', 'd > e', 'b > f')
    const order = (...names: string[]) => names.map(name => places.get(name)!.y)
    const [p, q] = order('p', 'q') as [number, number], [a, b, c, d] = order('a', 'b', 'c', 'd') as [number, number, number, number]
    expect([Math.sign(a - b), Math.sign(a - d), Math.sign(c - b), Math.sign(c - d)]).toEqual(Array(4).fill(Math.sign(p - q)))
  })

  it('puts the first ports on rows and half-rows, whatever is above them', () => {
    const places = arrange(['a', 'b', 'c', 'd'], [{ from: 'a', to: 'b', out: 20, into: 20 }, { from: 'a', to: 'c', out: 20, into: 45 }, { from: 'c', to: 'd', out: 45, into: 20 }], name => name === 'c' ? { width: 110, height: 75, first: 45 } : BOX)
    const [a, b, c, d] = ['a', 'b', 'c', 'd'].map(name => places.get(name)!.y + (name === 'c' ? 45 : 20)) as [number, number, number, number]
    expect(c).toBe(d)
    for (const one of [b, c])
      expect(Math.abs(one - a) % 36).toBe(0)
  })

  it('keeps a chain on one row, between two steps that are on others', () => {
    const places = place('s t a b c d x', 's > a', 't > a', 'a > b', 'b > c', 'c > d', 'c > x')
    expect(['b', 'c'].map(name => places.get(name)!.y)).toEqual(Array(2).fill(places.get('a')!.y))
  })

  it('puts no step over another, and keeps a chain straight beside a link that skips it', () => {
    const places = place('a b c d', 'a > b', 'b > c', 'c > d', 'a > d 40')
    expect(places.get('b')!.y).toBe(places.get('c')!.y)
    const wide = place('s a b c d e', ...['a', 'b', 'c', 'd', 'e'].map(name => `s > ${name}`))
    const tops = ['a', 'b', 'c', 'd', 'e'].map(name => wide.get(name)!.y).sort((one, other) => one - other)
    expect(tops.slice(1).map((top, index) => top - tops[index]!)).toEqual(Array(4).fill(72))
    expect(tops[0]).toBe(0)
  })

  it('always places the same flow in the same way, even one that is wrong', () => {
    const circle = () => place('a b c d', 'a > b', 'b > a', 'c > c')
    expect(circle().size).toBe(4)
    expect(circle()).toEqual(circle())
    expect(arrange([], [], () => BOX).size).toBe(0)
  })
})

describe('settle', () => {
  const size = () => ({ width: 100, height: 50 })

  it('leaves the others in order when nothing was moved', () => {
    const arranged = new Map([['a', { x: 0, y: 0 }], ['b', { x: 0, y: 72 }]])
    expect(settle(['a', 'b'], arranged, size, {})).toEqual(arranged)
  })

  it('puts a new step below what is in its way', () => {
    const arranged = new Map([['a', { x: 0, y: 0 }], ['b', { x: 0, y: 72 }], ['new', { x: 164, y: 0 }]])
    const places = settle(['a', 'b', 'new'], arranged, size, { a: { x: 150, y: 10 }, b: { x: 200, y: 90 }, gone: { x: 164, y: 0 } })
    expect(places.get('a')).toEqual({ x: 150, y: 10 })
    expect(places.get('new')).toEqual({ x: 164, y: 162 })
    expect(places.size).toBe(3)
  })
})
