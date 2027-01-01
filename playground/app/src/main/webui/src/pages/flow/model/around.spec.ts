import { expect, it } from 'vitest'
import type { Module, StepType } from '@/domain/flow'
import { around, framesOf, offered, told } from '@/pages/flow/model/around'

const duration = { properties: { after: { type: 'string', format: 'duration' } } }
const wrapper = (name: string) => ({ wrapper: `safe.${name}`, description: '', settings: duration })
const frames = framesOf([{ name: 'safe', description: '', pictogram: 'M1 1', connection: null, types: [], wrappers: [wrapper('limit'), wrapper('retry')] } satisfies Module])
const typeWith = (...options: string[]) => ({ options }) as unknown as StepType
const namesOf = (some: { name: string }[]) => some.map(frame => frame.name)

it('puts the closest to the step last, whatever the order of the text', () => {
  expect(namesOf(around({ nonFatal: true, with: { 'safe.retry': null, 'safe.limit': {} } }, frames))).toEqual(['non-fatal', 'retry', 'limit'])
  expect(around({}, frames)).toEqual([])
  expect(around({ nonFatal: false }, frames)).toEqual([])
})

it('shows one that no module has', () => {
  expect(namesOf(around({ with: { 'other.cache': {}, 'safe.limit': {} } }, frames))).toEqual(['cache', 'limit'])
})

it('offers what the type can have, and the step has not', () => {
  expect(namesOf(offered({ with: { 'safe.retry': {} } }, typeWith('nonFatal', 'with'), frames))).toEqual(['non-fatal', 'limit'])
  expect(offered({}, typeWith('maxParallelism'), frames)).toEqual([])
  expect(offered({}, undefined, frames)).toEqual([])
})

it('has a wrapper for each output of the failures, the first that is tried the closest', () => {
  const step = { nonFatal: true, with: { 'safe.retry': {} }, onError: { gone: { matching: 'HTTP 404' }, late: { if: 'is-late' }, away: { type: 'ConnectException' }, other: null } }
  const all = around(step, frames)
  expect(all.map(({ id, input, output }) => [id, input, output])).toEqual([['nonFatal', undefined, undefined], ['onError.other', undefined, 'other'], ['onError.away', undefined, 'away'], ['onError.late', 'if late', 'late'], ['onError.gone', undefined, 'gone'], ['safe.retry', undefined, undefined]])
  expect(all.map(told)).toEqual(['', 'any', 'ConnectException', 'if', 'HTTP 404', ''])
})

it('offers one output for all the failures, and as many as it takes for some', () => {
  const type = typeWith('onError')
  expect(namesOf(offered({}, type, frames))).toEqual(['on error', 'on error, by type', 'on error, by message', 'on error, chosen by a step'])
  expect(namesOf(offered({ onError: { gone: { matching: '' } } }, type, frames))).toHaveLength(4)
  expect(namesOf(offered({ onError: { other: null } }, type, frames))).toEqual(['on error, by type', 'on error, by message', 'on error, chosen by a step'])
  expect(offered({}, type, frames, true)).toEqual([])
})

it('tells what it is set to', () => {
  const [limit] = around({ with: { 'safe.limit': { after: 'PT1M30S', maxCalls: 4 } } }, frames)
  expect(told(limit!)).toBe('after 1m30s, max calls 4')
  /* It may be written by hand */
  expect(told({ ...limit!, set: { after: 10 } })).toBe('after 10')
})
