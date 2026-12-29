import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import NewFlow from '@/pages/flows/NewFlow.vue'

let made: { title: string; yaml: string }[]

beforeEach(() => {
  made = []
  vi.stubGlobal('fetch', vi.fn(async (_: string, options: RequestInit) => {
    made.push(JSON.parse(String(options.body)))
    return new Response(JSON.stringify({ payload: { id: 'f' } }), { headers: { 'Content-Type': 'application/json' } })
  }))
})
afterEach(() => vi.unstubAllGlobals())
enableAutoUnmount(afterEach)

function open() {
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/:rest(.*)*', component: { template: '<i />' } }] })
  const page = mount(NewFlow, { props: { workspace: 'default' }, global: { plugins: [router] }, attachTo: document.body })
  const from = (words: string) => page.findAll('.switch button').find(one => one.text() === words)!.trigger('click')
  const submit = async () => {
    await page.get('form').trigger('submit')
    await flushPromises()
  }
  return { page, router, from, submit }
}

it('opens a new flow, without a name', async () => {
  const { page, router, submit } = open()
  expect(page.find('textarea').exists()).toBe(false)
  await submit()
  expect(made).toEqual([{ title: 'Untitled', yaml: expect.stringContaining('type: flow.text') }])
  expect(router.currentRoute.value.path).toBe('/flows/f')
})

it('takes a text in JSON, and tells when it is something else', async () => {
  const { page, from, submit } = open()
  await from('From JSON')
  await page.get('textarea').setValue('steps: {}')
  await submit()
  expect(page.get('.form-error').text()).toContain("This isn't JSON")
  expect(made).toEqual([])
  await page.get('textarea').setValue('{"steps": {"a": {"type": "x"}}}')
  await submit()
  expect(made).toEqual([{ title: 'Untitled', yaml: 'steps:\n  a:\n    type: x\n' }])
})

it('takes a file, which tells its format and its title', async () => {
  const { page, from, submit } = open()
  await from('From JSON')
  const field = page.get<HTMLInputElement>('[type="file"]')
  Object.defineProperty(field.element, 'files', { value: [new File(['steps: {} # none\n'], 'my.flow.yml')] })
  await field.trigger('change')
  await flushPromises()
  await submit()
  expect(made).toEqual([{ title: 'my.flow', yaml: 'steps: {} # none\n' }])
})
