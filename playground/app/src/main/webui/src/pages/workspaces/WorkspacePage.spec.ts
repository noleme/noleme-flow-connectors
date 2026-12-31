import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import WorkspacePage from '@/pages/workspaces/WorkspacePage.vue'

const YAML = '# Of the team\nconnections:\n  store: { type: web, config: { base: a } }\n'

afterEach(() => vi.unstubAllGlobals())
enableAutoUnmount(afterEach)

it('changes the connections of a workspace, and saves them with what else its text has', async () => {
  const saved: unknown[] = []
  vi.stubGlobal('fetch', vi.fn(async (url: string, options: RequestInit = {}) => {
    const workspace = { id: 'team', name: 'Team', description: '', badge: '', version: 3, yaml: YAML, flows: 1 }
    if (options.method === 'PUT')
      saved.push(JSON.parse(String(options.body)))
    const payload = url.endsWith('/check') ? [{ name: 'store', type: 'web', config: {}, scope: 'WORKSPACE', problems: [] }, { name: 'of-all', type: 'web', config: {}, scope: 'EVERYWHERE', problems: [] }, { name: 'given', type: 'web', config: { token: { secret: 'SHOP_TOKEN' } }, scope: 'PROVISIONED', problems: [] }]
      : url.startsWith('/api/modules') ? [{ name: 'web', description: '', pictogram: null, connection: { type: 'web', description: 'A server', settings: { properties: { base: { type: 'string' } } } }, types: [], wrappers: [] }]
        : url === '/api/workspaces' ? [workspace] : { ...workspace, ...(saved.at(-1) ?? {}) }
    return new Response(JSON.stringify({ payload }), { headers: { 'Content-Type': 'application/json' } })
  }))
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/:rest(.*)*', component: WorkspacePage }] })
  const page = mount(WorkspacePage, { props: { id: 'team' }, global: { plugins: [router] }, attachTo: document.body })
  await flushPromises()
  expect(page.findAll('.step-panel-more summary').map(one => one.text())).toEqual(['Shared with all workspaces 1', 'Provisioned 1'])
  expect(page.findAll('[aria-label="Shared connection given"] input')).toEqual([])
  expect(page.get('[aria-label="Shared connection given"] .secret').text()).toBe('Secret SHOP_TOKEN')
  expect(page.get('[aria-label="Shared connection given"] .setting-words').text()).toBe('Not set: base')
  expect(page.get('[type="submit"]').attributes('disabled')).toBeDefined()

  await page.get('[aria-label="base"]').setValue('b')
  await page.get('.dropdown-item').trigger('click')
  await page.get('form').trigger('submit')
  await flushPromises()
  expect(saved).toEqual([{ version: 3, name: 'Team', description: '', badge: '', yaml: YAML.replace('base: a', 'base: b').trimEnd() + '\n  my-web:\n    type: web\n' }])
  expect(page.get('[type="submit"]').attributes('disabled')).toBeDefined()
  expect(page.get('.workspace-actions .btn-danger').attributes('disabled')).toBeDefined()
})
