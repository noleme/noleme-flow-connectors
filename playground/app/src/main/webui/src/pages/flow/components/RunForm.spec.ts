import { mount } from '@vue/test-utils'
import { expect, it } from 'vitest'
import RunForm from '@/pages/flow/components/RunForm.vue'

const INPUTS = [{ key: 'day', schema: { type: 'string', default: 'today' }, step: 'day', takenBy: [] }, { key: 'codes', schema: { type: 'array', items: { type: 'string' }, description: 'Which departments' }, step: 'codes', takenBy: [] }]
/* Nothing in a dialog that isn't open can have the focus */
HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', '') }
const form = (more = {}) => mount(RunForm, { props: { inputs: INPUTS, values: {}, missing: [], why: '', turns: 'disabled', api: 'disabled', isBusy: false, ...more }, slots: { schedule: '<i class="turns" />', api: '<i class="api" />' }, attachTo: document.body })
const sections = (one: ReturnType<typeof form>) => one.findAll('.run-section').map(section => [section.get('summary').text().split(' ')[0], section.attributes('open') !== undefined])

it('opens a window with the inputs and the schedule', async () => {
  const one = form({ values: { day: 'monday' }, turns: 'every hour' })
  expect([one.find('dialog').exists(), one.get('.run-cog').attributes('title')]).toEqual([false, 'day: monday\ncodes: its default\nschedule: every hour\nAPI: disabled'])
  await one.get('.run-cog').trigger('click')
  expect(sections(one)).toEqual([['Inputs', true], ['Scheduling', false], ['API', false]])
  expect(one.get('.run-inputs').text()).toContain('Which departments')
  await one.get('.run-inputs input').setValue('today')
  expect(one.emitted('set')).toEqual([['day', 'today']])
  await one.get('dialog').trigger('close')
  expect(one.find('dialog').exists()).toBe(false)
  one.vm.open('schedule')
  await one.vm.$nextTick()
  expect(sections(one)).toEqual([['Inputs', false], ['Scheduling', true], ['API', false]])
  one.vm.open('api')
  await one.vm.$nextTick()
  expect(sections(one)).toEqual([['Inputs', false], ['Scheduling', false], ['API', true]])
  expect([one.find('.turns').exists(), one.find('.api').exists()]).toEqual([true, true])
  one.unmount()
})

it('sets a switch, whether its value is of this page or a text of the server', async () => {
  const one = form({ inputs: ['send', 'quiet', 'usual'].map(key => ({ key, schema: { type: 'boolean', default: key === 'usual' } })), values: { send: 'true', quiet: false } })
  await one.get('.run-cog').trigger('click')
  expect(one.findAll('.run-inputs select').map(field => (field.element as HTMLSelectElement).value)).toEqual(['true', 'false', 'true'])
  await one.findAll('.run-inputs select')[2]!.setValue('false')
  expect(one.emitted('set')).toEqual([['usual', false]])
  one.unmount()
})

it('changes a list by its items, from those of its default', async () => {
  const one = form({ inputs: [{ key: 'codes', schema: { ...INPUTS[1]!.schema, default: ['92', '95'] } }] })
  await one.get('.run-cog').trigger('click')
  expect(one.findAll('.setting-item input').map(item => (item.element as HTMLInputElement).value)).toEqual(['92', '95'])
  await one.findAll('.setting-item input')[1]!.setValue('2A')
  await one.findAll('.setting-item button')[0]!.trigger('click')
  await one.findAll('.run-inputs button').at(-2)!.trigger('click')
  expect(one.emitted('set')).toEqual([['codes', ['92', '2A']], ['codes', ['95']], ['codes', ['92', '95', '']]])

  const enter = new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true })
  one.find('.setting-item input').element.dispatchEvent(enter)
  expect(enter.defaultPrevented).toBe(true)
  one.unmount()
})

it('takes a value in JSON as it is typed', async () => {
  const one = form({ inputs: [{ key: 'order', schema: { format: 'json', default: { lines: [] } } }], values: { order: '"12"' } })
  await one.get('.run-cog').trigger('click')
  const field = one.get<HTMLTextAreaElement>('.run-inputs textarea')
  expect([field.element.value, field.attributes('placeholder')]).toEqual(['"12"', 'default: {"lines":[]}'])
  await field.setValue('{"lines": [1.0]}')
  expect(one.emitted('set')).toEqual([['order', '{"lines": [1.0]}']])
  one.unmount()
})

it('asks for what is missing before it runs', async () => {
  const one = form({ missing: ['codes'] })
  await one.get('.btn-go').trigger('click')
  await one.vm.$nextTick()
  expect(one.emitted('run')).toBeUndefined()
  expect(one.findAll('.setting-wrong').map(wrong => wrong.text())).toEqual(['A run needs a value here'])
  expect(document.activeElement!.textContent).toBe('Add one')

  await one.setProps({ values: { codes: ['35'] }, missing: [] })
  expect(one.find('.setting-wrong').exists()).toBe(false)
  await one.get('.run-inputs').trigger('submit')
  expect([one.emitted('run'), one.find('dialog').exists()]).toEqual([[[]], false])
  one.unmount()
})

it('only has the schedule without inputs, and tells why it can\'t run', async () => {
  const one = form({ inputs: [], why: 'Fix the problems below first' })
  await one.get('.run-cog').trigger('click')
  expect(sections(one)).toEqual([['Scheduling', true], ['API', false]])
  expect(one.get('.btn-go').attributes()).toMatchObject({ disabled: '', title: 'Fix the problems below first' })
  one.unmount()
})
