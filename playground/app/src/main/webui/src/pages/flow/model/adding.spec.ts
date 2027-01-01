import { expect, it } from 'vitest'
import type { Module, StepType } from '@/domain/flow'
import { groupsOf, linkBack, newStep, reachable } from '@/pages/flow/model/adding'

const type = (name: string, inputs: [string, string[]][], outputs: string[], description = ''): StepType => ({
  type: name, description, kind: 'pipe', connection: null, options: [], settings: { properties: {} },
  inputs: inputs.map(([one, accepts]) => ({ name: one, type: accepts[0]!, accepts, isSetting: false })), outputs: outputs.map((of, i) => ({ name: outputs.length > 1 ? `o${i}` : 'value', type: of })),
})
const SPLIT = type('shop.split', [['value', ['Text']]], ['Order', 'Text'])
const PRICE = type('shop.price', [['order', ['Order']], ['other', ['Order']], ['note', ['Text']]], ['Text'], 'Splits nothing')
const TYPES = new Map([SPLIT, PRICE].map(one => [one.type, one]))

it('links a new step to the one it follows, once', () => {
  const flow = { steps: { split: { type: 'shop.split' }, 'split-2': {}, price: {} } }
  expect(newStep(flow, TYPES, SPLIT, { after: 'split', link: null })).toEqual({ name: 'split-3', step: { type: 'shop.split', in: ['split.o1'], config: {} } })
  expect(newStep(flow, TYPES, PRICE, { after: 'split', link: null })).toEqual({ name: 'price-2', step: { type: 'shop.price', in: ['split.o0', '', ''], config: {} } })
  expect(newStep({}, TYPES, { ...SPLIT, type: 'flows.été à la mer v1.2' }, { after: null, link: null }).name).toBe('t-la-mer-v1-2')
  expect(newStep({}, TYPES, SPLIT, { after: null, link: null })).toEqual({ name: 'split', step: { type: 'shop.split', in: [''], config: {} } })
})

const module = (name: string, ...types: StepType[]): Module => ({ name, description: '', pictogram: null, connection: null, types, wrappers: [] })

it('links a new step to what a link was pulled from', () => {
  const flow = { steps: { split: { type: 'shop.split' }, price: { type: 'shop.price' } } }
  const out = { step: 'split', port: 'o1', isOutput: true }, into = { step: 'price', port: 'other', isOutput: false }
  expect(newStep(flow, TYPES, PRICE, { after: null, link: out }).step.in).toEqual(['', '', 'split.o1'])
  expect(newStep(flow, TYPES, SPLIT, { after: null, link: into }).step.in).toEqual([''])
  expect(linkBack(flow, TYPES, SPLIT, 'split-2', into)).toBe('split-2.o0')

  const modules = [module('shop', SPLIT, PRICE), module('flow', type('flow.count', [], ['Integer']))]
  const names = (link: typeof out) => reachable(modules, flow, TYPES, link).map(one => [one.name, ...one.types.map(({ type }) => type)])
  expect(names(out)).toEqual([['shop', 'shop.split', 'shop.price']])
  expect(names(into)).toEqual([['shop', 'shop.split']])
})

it('links a new step to the failures of another, or to what decides on them', () => {
  const FAILED = 'com.noleme.flow.connect.module.item.Failed'
  const over = type('shop.is-over', [['value', ['Order']]], ['java.lang.Boolean']), show = type('shop.show', [['value', ['Text', FAILED]]], ['Text'])
  const flow = { steps: { split: { type: 'shop.split', onError: { late: { if: '' }, other: {} } } } }
  const late = { step: 'split', port: 'late', isOutput: true }, decides = { step: 'split', port: 'if late', isOutput: false }
  expect(newStep(flow, TYPES, show, { after: null, link: late }).step.in).toEqual(['split.late'])
  expect(linkBack(flow, TYPES, over, 'is-over', decides)).toBe('is-over')
  const found = (link: typeof late) => reachable([module('shop', SPLIT, PRICE, over, show)], flow, TYPES, link).flatMap(one => one.types.map(({ type }) => type))
  expect([found(late), found(decides)]).toEqual([['shop.show'], ['shop.is-over']])
})

it('puts the types of a kind together, in the order of their module', () => {
  const of = (kind: string, name: string) => ({ ...type(name, [], []), kind })
  const all = [module('shop', of('pipe', 'price'), of('join', 'merge'), of('input', 'who'), of('unknown', 'odd'), of('join', 'add'), of('accumulate', 'count'), of('stream', 'each'))]
  expect(groupsOf(all, '')[0]!.types.map(one => one.type.type)).toEqual(['who', 'each', 'count', 'merge', 'add', 'price', 'odd'])
})

it('groups the types by module, unless some are looked for', () => {
  const all = [module('shop', PRICE, SPLIT), module('flow', type('flow.count', [], ['Integer']))]
  expect(groupsOf(all, ' ').map(group => [group.module?.name, group.types.length])).toEqual([['shop', 2], ['flow', 1]])
  expect(groupsOf(all, 'spl').map(group => group.types.map(one => one.type.type))).toEqual([['shop.split', 'shop.price']])
  expect(groupsOf(all, 'nope')).toEqual([{ module: null, types: [] }])
})
