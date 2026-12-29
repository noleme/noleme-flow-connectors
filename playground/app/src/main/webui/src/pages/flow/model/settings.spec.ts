import { expect, it } from 'vitest'
import type { Setting, StepType } from '@/domain/flow'
import { blank, givenAs, isInput, pathOf, settingsOf, takes, typed } from '@/pages/flow/model/settings'

const TEXT: Setting = { type: 'string' }

it('names a setting as the server does', () => {
  expect(pathOf(['words', 1, 'word'])).toBe('words[1].word')
  expect(pathOf(['ends', 'x'])).toBe('ends.x')
})

it('gives a run its values as texts', () => {
  expect([undefined, 'ada', 5, [], ['35', '', '2A'], [35, undefined, { b: 1 }]].map(givenAs)).toEqual(['', 'ada', '5', '[]', '["35","2A"]', '[35,{"b":1}]'])
})

it('tells which inputs of a run a setting can take', () => {
  const inputs: Record<string, Setting> = { text: TEXT, choice: { type: 'string', enum: ['a'] }, date: { type: 'string', format: 'date' }, number: { type: 'number' }, list: { type: 'array', items: TEXT } }
  const taken = (setting: Setting) => Object.keys(inputs).filter(name => takes(setting, inputs[name]!)).join(' ')
  expect(taken(TEXT)).toBe('text choice date number')
  expect(taken({ type: 'integer' })).toBe('number')
  expect(taken({ type: 'string', enum: ['a', 'b'] })).toBe('text choice date')
  expect(taken({ type: 'array', items: TEXT })).toBe('list')
  expect(taken({ type: 'boolean' })).toBe('')
  expect(taken({})).toBe('text choice date number list')
  expect(['${day}', 'a ${day}', '$${day}', 5].map(isInput)).toEqual([true, false, false, false])
})

it('leaves out what was not filled', () => {
  expect(blank({ type: 'object', properties: { a: TEXT, on: { type: 'boolean' }, many: { type: 'array', items: TEXT }, maybe: { type: 'boolean' } }, required: ['a', 'on', 'many'] })).toEqual({ on: false, many: [] })
  const settings = { properties: { name: TEXT, first: { type: 'integer', default: 5 } }, required: ['name'] }
  expect(settingsOf({ kind: 'sample', settings } as unknown as StepType, 'look')).toEqual({ name: 'look' })
  /* That of someone else's module may be the name of anything */
  expect(settingsOf({ kind: 'from', settings } as unknown as StepType, 'look')).toEqual({})
})

it('keeps what can’t be right, for the problems to tell', () => {
  expect(typed({ type: 'integer' }, '12', true)).toBe(12)
  expect(typed({ type: 'integer' }, 'a few', true)).toBe('a few')
  expect(typed({ type: 'integer' }, '', true)).toBeUndefined()
  expect(typed(TEXT, '12', true)).toBe('12')
  expect(typed(TEXT, '', true)).toBe('')
  expect(typed(TEXT, '', false)).toBeUndefined()
})

it('reads what can be anything as the YAML would', () => {
  for (const [text, value] of [['3', 3], ['a few', 'a few'], ['true', true], ['[1, "a"]', [1, 'a']], ['', undefined], ['null', 'null']] as const)
    expect(typed({}, text, true)).toEqual(value)
})
