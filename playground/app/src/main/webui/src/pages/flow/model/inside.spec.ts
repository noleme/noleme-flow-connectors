import { expect, it } from 'vitest'
import { insideOf } from '@/pages/flow/model/inside'

it('draws the nodes of a slice between its ports', () => {
  const view = insideOf({
    inputs: { value: 'in0' }, outputs: { valid: 'n1', rejected: 'n1' },
    nodes: [
      { id: 'n0', kind: 'pipe', label: null, at: 'Shop.java:3', slices: [], from: ['in0'], settings: [] },
      { id: 'n1', kind: 'pipe', label: 'check', at: null, slices: ['rules'], from: ['n0'], settings: ['in0'] },
    ],
  })
  expect(view.nodes.map(({ label, kind }) => [label, kind])).toEqual([['value', null], ['pipe', 'pipe'], ['check', 'pipe'], ['valid', null], ['rejected', null]])
  expect(view.nodes.map(node => node.x)).toEqual([...view.nodes.map(node => node.x)].sort((a, b) => a - b))
  expect(view.lines).toHaveLength(4)
  expect(view.settings).toHaveLength(1)
  expect(view.width).toBeGreaterThan(2 * 128)
  expect(Math.max(...view.nodes.map(node => node.y + node.height))).toBe(view.height)
  /* The middle of a node is on the row of the port that it follows */
  const [value, , check] = view.nodes.map(node => node.y + node.height / 2)
  expect(Math.abs(check! - value!) % 14).toBe(0)
})
