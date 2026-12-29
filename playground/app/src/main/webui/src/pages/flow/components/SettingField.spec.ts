import { mount } from '@vue/test-utils'
import { expect, it } from 'vitest'
import type { Problem, Setting } from '@/domain/flow'
import SettingField from '@/pages/flow/components/SettingField.vue'
import { blank } from '@/pages/flow/model/settings'

const LIMITS: Setting = {
  type: 'object', required: ['words'],
  properties: {
    words: { type: 'array', items: { type: 'object', properties: { word: { type: 'string' }, times: { type: 'integer', minimum: 1, maximum: 9, default: 2 } }, required: ['word'] } },
    tags: { type: 'array', items: { type: 'string' } },
  },
}
const field = (schema: Setting, value: unknown, problems: Problem[] = []) => mount(SettingField, { props: { path: ['limits'], schema, value, isRequired: true, problems, isEditable: true } })

it('goes to the settings in a list of records', async () => {
  const problem = { step: 'a', setting: 'limits.words[1].times', message: 'takes 1 to 9, but got 10' }
  const form = field(LIMITS, { words: [{ word: 'a' }, { word: 'b', times: 10 }], tags: ['x', 'y'] }, [problem])
  expect(form.findAll('input').map(input => input.element.value)).toEqual(['a', '', 'b', '10', 'x', 'y'])
  expect(form.findAll('.setting-wrong').map(one => one.text())).toEqual([problem.message])
  expect(form.find('input[aria-label="times"]').attributes('placeholder')).toBe('default: 2')

  await form.findAll('input')[3]!.setValue('3')
  await form.findAll('button').find(button => button.attributes('aria-label') === 'Remove tags 1')!.trigger('click')
  await form.findAll('button').filter(button => button.text() === 'Add one')[0]!.trigger('click')
  expect(form.emitted('set')).toEqual([
    [['limits', 'words', 1, 'times'], 3],
    [['limits', 'tags'], ['y']],
    [['limits', 'words'], [{ word: 'a' }, { word: 'b', times: 10 }, {}]],
  ])
})

it('takes an input of the run, or a variable', async () => {
  const inputs = [{ key: 'now.date', schema: { type: 'string', format: 'date' }, isVariable: true }, { key: 'day', schema: { type: 'string', format: 'date' }, step: 'day', takenBy: [] }, { key: 'most', schema: { type: 'number' }, step: 'most', takenBy: [] }]
  const offering = (schema: Setting, value: unknown) => mount(SettingField, { props: { path: ['limits'], schema, value, isRequired: false, problems: [], isEditable: true, inputs } })

  const text = offering({ type: 'string' }, 'crawled/.csv')
  expect(text.findAll('option').map(option => option.text())).toEqual(['${ }', 'day', 'most', 'now.date'])
  expect(text.findAll('optgroup').map(group => group.attributes('label'))).toEqual(['Inputs', 'Variables'])
  text.find('input').element.setSelectionRange(8, 8)
  await text.find('select').setValue('day')
  expect(text.emitted('set')).toEqual([[['limits'], 'crawled/${day}.csv']])
  expect(text.find('select').element.value).toBe('')

  const number = offering({ type: 'integer' }, 5)
  await number.find('select').setValue('most')
  expect(number.emitted('set')).toEqual([[['limits'], '${most}']])
  await number.setProps({ value: '${most}' })
  expect(number.find('input').exists()).toBe(false)
  expect(number.find('code').text()).toBe('${most}')
  await number.find('button').trigger('click')
  expect(number.emitted('set')![1]).toEqual([['limits'], undefined])

  const list = offering({ type: 'array', items: { type: 'integer' } }, [1])
  await list.find('select').setValue('most')
  expect(list.emitted('set')).toEqual([[['limits', 0], '${most}']])
  expect(field({ type: 'string' }, 'one').find('select').exists()).toBe(false)
})

it('has the settings of the record that is chosen', async () => {
  const way = (name: string, properties: Record<string, Setting>, required: string[]): Setting => ({ type: 'object', description: `By ${name}`, properties: { on: { const: name }, ...properties }, required: ['on', ...required] })
  const trip: Setting = { type: 'object', oneOf: [way('ROAD', { wheels: { type: 'integer' }, to: { type: 'string' } }, ['to']), way('RAIL', { line: { type: 'string' }, to: { type: 'string' }, stops: { type: 'array', items: { type: 'string' } } }, ['stops'])] }
  const problem = { step: 'a', setting: 'limits.on', message: 'takes one of ROAD, RAIL' }
  const form = field(trip, { on: 'ROAD', wheels: 3, to: 'Brest' }, [problem])
  expect(form.findAll('input').map(input => input.attributes('aria-label'))).toEqual(['wheels', 'to'])
  expect(form.text()).toContain('By ROAD')
  expect(form.find('.setting-wrong').text()).toBe(problem.message)

  await form.find('select').setValue('RAIL')
  await form.findAll('input')[0]!.setValue('4')
  expect(form.emitted('set')).toEqual([[['limits'], { on: 'RAIL', stops: [], to: 'Brest' }], [['limits', 'wheels'], 4]])

  /* Before anything is chosen, there is only the choice */
  expect(field(trip, undefined).findAll('input')).toHaveLength(0)
  expect(blank(trip)).toEqual({ on: 'ROAD' })
})

it('tells a default from an example', () => {
  const hint = (schema: Setting) => field(schema, undefined).find('input').attributes('placeholder')
  expect(hint({ type: 'number', default: 100, examples: [5] })).toBe('default: 100')
  expect(hint({ type: 'number', examples: [100] })).toBe('e.g. 100')
  expect(hint({ type: 'string', format: 'duration' })).toBe('e.g. PT1M30S')
  expect(field({ type: 'string', enum: ['a', 'b'], default: 'b' }, undefined).find('option').text()).toBe('default: b')
  expect(field({ type: 'string', format: 'date', default: '2026-12-25' }, undefined).find('.setting-title').text()).toContain('default: 2026-12-25')
})

it('has room for a text of several lines, even before there is any', async () => {
  const form = field({ type: 'string', format: 'multiline', examples: ['one\ntwo'] }, undefined)
  expect(form.find('textarea').attributes('placeholder')).toBe('e.g. one\ntwo')
  await form.find('textarea').setValue('first\nsecond')
  expect(form.emitted('set')).toEqual([[['limits'], 'first\nsecond']])
  expect(field({ type: 'string' }, 'one').find('textarea').exists()).toBe(false)
})

it('tells what a list that is left out is', () => {
  const legend = (more: Setting) => field({ type: 'array', items: {}, ...more }, undefined).find('legend').text()
  expect([legend({ default: [35, 'a'] }), legend({ examples: [[75]] }), legend({})]).toEqual(['limits default: [35,"a"]', 'limits e.g. [75]', 'limits'])
})

it('shows what a switch is when it is left out', () => {
  expect((field({ type: 'boolean', default: true }, undefined).find('input').element as HTMLInputElement).checked).toBe(true)
  expect((field({ type: 'boolean', default: true }, false).find('input').element as HTMLInputElement).checked).toBe(false)
})

it('leaves what is being typed as it is', async () => {
  const form = field({ type: 'number' }, 1)
  const input = form.find('input')
  await input.setValue('1.')
  await form.setProps({ value: 1 })
  expect(input.element.value).toBe('1.')
  await input.trigger('blur')
  expect(input.element.value).toBe('1')
})

it('picks in a list of choices, in their order', async () => {
  const form = field({ type: 'array', items: { type: 'string', enum: ['EUR', 'USD', 'GBP'] } }, ['GBP'])
  await form.find('input').setValue(true)
  expect(form.emitted('set')).toEqual([[['limits'], ['EUR', 'GBP']]])
})
