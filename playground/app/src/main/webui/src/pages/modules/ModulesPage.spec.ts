import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import type { Module, StepType } from '@/domain/flow'
import ModulePage from '@/pages/modules/ModulePage.vue'
import ModulesPage from '@/pages/modules/ModulesPage.vue'

const type = (name: string, kind: string, properties = {}): StepType => ({
  type: name, description: `What \`${name}\` does`, kind, connection: null, options: [], inputs: [], outputs: [{ name: 'value', type: 'java.lang.String' }], settings: { type: 'object', properties },
})
const MODULES: Module[] = [
  { name: 'doors', description: 'Opens **doors**.\n\n- One\n- Two', pictogram: null, connection: { type: 'doors', description: 'A house', settings: { properties: { key: { type: 'string', description: 'As in `K1`' }, login: { type: 'object', properties: { user: { type: 'string' }, password: { type: 'object', properties: { secret: { type: 'string' } } } }, required: ['user'] } } } }, wrappers: [], types: [type('doors.go', 'pipe'), type('doors.all', 'stream', { few: { type: 'integer', description: 'How many' } }), type('doors.end', 'accumulate')] },
  { name: 'care', description: 'Goes around', pictogram: null, connection: null, wrappers: [{ wrapper: 'care.twice', description: 'Again', settings: { properties: { times: { type: 'integer' } } } }], types: [] },
]

beforeEach(() => vi.stubGlobal('fetch', vi.fn(async () => Response.json({ payload: MODULES }))))
afterEach(() => vi.unstubAllGlobals())
enableAutoUnmount(afterEach)

async function open(component: typeof ModulesPage | typeof ModulePage, props: Record<string, string>) {
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/:rest(.*)*', component: { template: '<i />' } }] })
  const page = mount(component as typeof ModulePage, { props: { workspace: 'default', ...props } as never, global: { plugins: [router] }, attachTo: document.body })
  await flushPromises()
  return page
}

it('counts what each module has, by family', async () => {
  const page = await open(ModulesPage, {})
  const [doors, care] = page.findAll('.module')
  expect(doors!.get('p').html()).toContain('Opens <strong>doors</strong>.')
  expect(doors!.text()).not.toContain('Two')
  expect(doors!.findAll('.module-counts li').map(one => one.text())).toEqual(['2 stream: start/end point', '1 function', 'Connects to another system'])
  expect(care!.findAll('.module-counts li').map(one => one.text())).toEqual(['1 wrapper'])
})

it('puts the steps of a family together, and tells the settings of one on demand', async () => {
  const page = await open(ModulePage, { name: 'doors' })
  expect(page.findAll('.page-desc li')).toHaveLength(2)
  expect(page.findAll('.module-part').map(part => [part.get('h2').text(), part.findAll('.type b').map(one => one.text())])).toEqual([
    ['Connection A house', []], ['Stream start/end point', ['doors.all', 'doors.end']], ['Function', ['doors.go']],
  ])
  expect(page.get('.type').text()).toContain('Settings: few')
  await page.get('.type').trigger('click')
  expect(page.get('dialog').text()).toContain('How many')
})

it('tells what is in a group of settings, and that a secret is given by its name', async () => {
  const page = await open(ModulePage, { name: 'doors' })
  const [key, login] = page.findAll('.module-box > .setting-list > dd')
  expect(key!.html()).toContain('<code>K1</code>')
  expect(login!.findAll('.setting-list dt').map(one => one.text())).toEqual(['user', 'password'])
  expect(login!.findAll('.setting-list dd').map(one => one.text())).toEqual(['string', 'name of a secret, optional'])
})
