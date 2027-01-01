import { describe, expect, it } from 'vitest'
import { sketchOf } from '@/pages/blueprints/sketch'

describe('sketchOf', () => {
  it('puts each step after those it follows, in the middle of the picture', () => {
    const { steps, links, viewBox } = sketchOf({ steps: { a: { type: 'm.a' }, b: { type: 'm.b', in: 'a.left' }, c: { type: 'm.c', in: ['b', 'a'] } } })
    expect(steps.map(step => [step.type, step.x])).toEqual([['m.a', 0], ['m.b', 70], ['m.c', 140]])
    expect(links).toHaveLength(3)
    const [x, , width] = viewBox.split(' ').map(Number) as [number, number, number]
    expect(x + width / 2).toBe(90)
  })

  it('puts a step after what decides on its failures', () => {
    const { steps, links } = sketchOf({ steps: { a: { onError: { late: { if: 'b' } } }, b: {} } })
    expect([steps.map(step => step.x), links.length]).toEqual([[70, 0], 1])
  })

  it('puts the steps on rows and half-rows, in an order that crosses no link', () => {
    const { steps } = sketchOf({ steps: { a: {}, b: { in: 'a' }, c: { in: 'a' }, d: { in: 'c' }, e: { in: 'b' } } })
    const y = Object.fromEntries(steps.map(step => [step.name, step.y]))
    expect(y).toEqual({ a: 28, b: 0, e: 0, c: 56, d: 56 })
  })

  it('makes room for a long flow', () => {
    const steps = Object.fromEntries(Array.from({ length: 12 }, (_, i) => [`s${i}`, { type: 'm.t', in: i ? [`s${i - 1}`] : [] }]))
    expect(Number(sketchOf({ steps }).viewBox.split(' ')[2])).toBe(12 * 40 + 11 * 30 + 40)
  })

  it('draws what it can of a flow that is wrong', () => {
    expect(sketchOf({}).steps).toEqual([])
    expect(sketchOf({ steps: { a: { in: 'gone' } } }).links).toEqual([])
  })
})
