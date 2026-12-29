import { describe, expect, it } from 'vitest'
import { arrange, settle } from '@/pages/flow/model/layout'

const place = (links: Record<string, string[]>) => arrange(Object.keys(links), name => links[name]!, () => ({ width: 100, height: 50 }))

describe('arrange', () => {
  it('puts each step after those before it', () => {
    const places = place({ c: ['b'], b: ['a'], a: [] })
    expect(places.get('a')!.x).toBeLessThan(places.get('b')!.x)
    expect(places.get('b')!.x).toBeLessThan(places.get('c')!.x)
    expect(places.get('a')!.y).toBe(places.get('c')!.y)
  })

  it('puts no step over another, nor over a link that skips it', () => {
    const places = place({ a: [], b: ['a'], c: ['b', 'a'], d: ['a'] })
    expect(places.get('b')!.y + 50).toBeLessThanOrEqual(places.get('d')!.y)
    const all = [...places.values()]
    for (const one of all)
      expect(all.filter(other => other !== one && other.x === one.x && Math.abs(other.y - one.y) < 50)).toEqual([])
  })

  it('keeps a branch away from the link that goes past it', () => {
    const places = place({ a: [], b: ['a'], c: ['b'], d: ['c', 'a'] })
    expect(places.get('d')!.y).toBe(places.get('a')!.y)
    const line = places.get('a')!.y + 25
    for (const name of ['b', 'c'])
      expect(line - (places.get(name)!.y + 50)).toBe(22)
  })

  it('keeps two branches as close as two steps, even if one is shorter', () => {
    const places = place({ a: [], b: ['a'], c: ['a'], d: ['b'], e: ['d', 'c'] })
    expect(places.get('c')!.y - places.get('b')!.y).toBe(72)
    expect(places.get('d')!.y).toBe(places.get('b')!.y)
    expect(places.get('e')!.y).toBe(places.get('a')!.y)
  })

  it('keeps a wide flow around the step that it starts from', () => {
    const links: Record<string, string[]> = { start: [] }
    for (let i = 0; i < 20; i++)
      Object.assign(links, { [`a${i}`]: ['start'], [`b${i}`]: [`a${i}`, 'start'], [`c${i}`]: [`b${i}`, 'start'] })
    const places = place(links)
    const middle = (letter: string) => (places.get(`${letter}0`)!.y + places.get(`${letter}19`)!.y) / 2
    for (const letter of ['a', 'b', 'c'])
      expect(Math.abs(middle(letter) - places.get('start')!.y)).toBeLessThan(30)
    expect(Math.min(...[...places.values()].map(one => one.y))).toBe(0)
  })

  it('puts a second start next to what it is for', () => {
    const places = place({ a: [], b: ['a'], rates: [], c: ['b', 'rates'] })
    expect(places.get('rates')!.x).toBe(places.get('b')!.x)
  })

  it('places steps that follow each other in a circle', () => {
    expect(place({ a: ['b'], b: ['a'], c: ['c'] }).size).toBe(3)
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
