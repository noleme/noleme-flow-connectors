import { expect, it } from 'vitest'
import type { StepType } from '@/domain/flow'
import { canLink, referencesOf } from '@/pages/flow/model/fits'
import { graphOf } from '@/pages/flow/model/graph'

const type = (name: string, inputs: [string, string[]][], outputs: [string, string][]): StepType => ({
  type: name, description: '', kind: 'pipe', connection: null, options: [], settings: {},
  inputs: inputs.map(([one, accepts]) => ({ name: one, type: accepts[0]!, accepts, isSetting: false })), outputs: outputs.map(([one, of]) => ({ name: one, type: of })),
})
const TYPES = new Map([
  type('start', [], [['value', 'Text']]),
  type('split', [['value', ['Text']]], [['left', 'Text'], ['right', 'Order']]),
  type('price', [['order', ['Order']], ['note', ['Text']]], [['value', 'Text']]),
].map(one => [one.type, one]))
const FLOW = { steps: { s: { type: 'start' }, two: { type: 'split', in: 's' }, p: { type: 'price', in: 'two.right' }, later: {} } }

it('only links what fits', () => {
  const graph = graphOf(FLOW, TYPES, [])
  expect(canLink(graph, 's', 'value', 'p', 'note')).toBe(true)
  expect(canLink(graph, 's', 'value', 'p', 'order')).toBe(false)
  expect(canLink(graph, 'later', 'value', 'p', 'note')).toBe(false)
})

it('doesn’t link in a loop', () => {
  const graph = graphOf(FLOW, TYPES, [])
  expect(canLink(graph, 'p', 'value', 'two', 'value')).toBe(false)
  expect(canLink(graph, 'two', 'left', 'two', 'value')).toBe(false)
  /* One that is there already doesn't stop the search */
  expect(canLink(graphOf({ steps: { a: { type: 'split', in: 'b.left' }, b: { type: 'split', in: 'a.left' }, s: { type: 'start' } } }, TYPES, []), 's', 'value', 'a', 'value')).toBe(true)
})

it('links failures, and what decides on them', () => {
  const FAILED = 'com.noleme.flow.connect.module.item.Failed'
  const types = new Map([...TYPES, ...[type('is-over', [['value', ['Order']]], [['value', 'java.lang.Boolean']]), type('show', [['value', [FAILED]]], [])].map(one => [one.type, one] as const)])
  const flow = { steps: { ...FLOW.steps, p: { ...FLOW.steps.p, onError: { late: { if: '' }, other: {} } }, over: { type: 'is-over', in: 'two.right' }, after: { type: 'is-over', in: 'p.other' }, seen: { type: 'show' } } }
  const graph = graphOf(flow, types, [])
  expect(canLink(graph, 'p', 'late', 'seen', 'value')).toBe(true)
  expect(canLink(graph, 'p', 'value', 'seen', 'value')).toBe(false)
  expect(canLink(graph, 'over', 'value', 'p', 'if late')).toBe(true)
  expect(canLink(graph, 's', 'value', 'p', 'if late')).toBe(false)
  /* It would wait for a failure that waits for it */
  expect(canLink(graph, 'after', 'value', 'p', 'if late')).toBe(false)
  expect(referencesOf({ steps: { p: flow.steps.p } }, types)).toEqual([{ ref: 'p', type: 'Text' }, { ref: 'p.other', type: FAILED }, { ref: 'p.late', type: FAILED }])
})

it('names an output when there are several', () => {
  expect(referencesOf(FLOW, TYPES)).toEqual([{ ref: 's', type: 'Text' }, { ref: 'two.left', type: 'Text' }, { ref: 'two.right', type: 'Order' }, { ref: 'p', type: 'Text' }])
})
