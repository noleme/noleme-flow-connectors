import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import RunLimits from '@/pages/activations/RunLimits.vue'

let sent: unknown[]
let refusal: string

beforeEach(() => {
  sent = []
  refusal = ''
  vi.stubGlobal('fetch', vi.fn(async (_: string, options: RequestInit) => {
    if (options.method === 'PUT')
      sent.push(JSON.parse(String(options.body)))
    return refusal
      ? Response.json({ status: { message: refusal } }, { status: 400 })
      : Response.json({ payload: { manual: { most: 32, running: 32, waiting: 5 }, scheduled: { most: 16, running: 1, waiting: 0 } } })
  }))
})
afterEach(() => vi.unstubAllGlobals())
enableAutoUnmount(afterEach)

it('shows how many runs go on, and changes how many can', async () => {
  const dialog = mount(RunLimits, { attachTo: document.body })
  await flushPromises()
  const [manual, scheduled] = dialog.findAll('input')
  expect([manual!, scheduled!].map(input => input.element.value)).toEqual(['32', '16'])
  expect(dialog.findAll('label small').map(told => told.text())).toEqual(['32 running, 5 waiting', '1 running, 0 waiting'])

  refusal = 'Each of the two limits goes from 1 to 1000 runs'
  await manual!.setValue(64)
  await dialog.get('form').trigger('submit')
  await flushPromises()
  expect(dialog.get('.form-error').text()).toBe(refusal)
  expect(dialog.emitted('close')).toBeUndefined()

  refusal = ''
  await dialog.get('form').trigger('submit')
  await flushPromises()
  expect(sent.at(-1)).toEqual({ manual: 64, scheduled: 16 })
  expect(dialog.emitted('close')).toHaveLength(1)
})
