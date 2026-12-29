import { expect, it } from 'vitest'
import { timelineOf } from '@/pages/flow/model/timeline'

const timing = (from: number, to: number) => ({ from, to, busy: to - from, slowest: 1 })

it('puts each step where it worked', () => {
  const { rows, ticks } = timelineOf({ last: timing(500, 1_000), first: timing(0, 250) })
  expect(rows.map(({ step, left, width }) => [step, left, width])).toEqual([['first', 0, 25], ['last', 50, 50]])
  expect(ticks.map(tick => tick.at)).toEqual([0, 200, 400, 600, 800, 1_000])
})

it('has a few round ticks, whatever the length', () => {
  for (const end of [0.02, 0.9, 1, 7, 61, 999, 12_345, 3_600_000]) {
    const { ticks } = timelineOf({ a: timing(0, end) })
    expect(ticks.length, `${end}`).toBeGreaterThan(2)
    expect(ticks.length, `${end}`).toBeLessThan(8)
    expect(ticks.at(-1)!.left).toBeLessThanOrEqual(100.001)
  }
  expect(timelineOf({}).rows).toEqual([])
})
