import { describe, expect, it } from 'vitest'
import { changeBetween, lineOf } from '@/components/yaml'

const FLOW = `description: about orders
steps:
  # orders: not this one
  "how many":
    type: flow.input-string
    config: { key: orders }
  checked: { type: a, in: orders }

  orders:
    checked: nor this one
other:
  late: 1`

it('finds where a step starts', () => {
  expect(['how many', 'checked', 'orders'].map(step => lineOf(FLOW, step))).toEqual([4, 7, 9])
})

it('finds nothing where there is no such step', () => {
  expect(['late', 'type', 'steps'].map(step => lineOf(FLOW, step))).toEqual([0, 0, 0])
  expect(lineOf('', 'a')).toBe(0)
})

describe('changeBetween', () => {
  it.each([['seed: 7\n', 'seed: 77\n'], ['aa', 'aaa'], ['aaa', 'a'], ['', 'x'], ['x', ''], ['same', 'same'], ['a: 1\nb: 2', 'a: 3\nb: 4']])('goes from %j to %j', (before, after) => {
    const { from, to, insert } = changeBetween(before, after)
    expect(before.slice(0, from) + insert + before.slice(to)).toBe(after)
  })
  it('replaces no more than it has to', () => {
    expect(changeBetween('a: 1\nb: 2\nc: 3', 'a: 1\nb: 25\nc: 3')).toEqual({ from: 9, to: 9, insert: '5' })
  })
})
