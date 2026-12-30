import { flushPromises, mount } from '@vue/test-utils'
import { expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import type { Workspace } from '@/domain/workspace'
import BlueprintsPage from '@/pages/blueprints/BlueprintsPage.vue'
import { workspaces } from '@/services/tools/workspace'

it('opens a flow from a blueprint with one click', async () => {
  const yaml = 'description: Copies\nsteps: { a: { type: x.start } }\n', sent: unknown[] = []
  vi.stubGlobal('fetch', vi.fn(async (url: string, options: RequestInit = {}) => {
    if (options.method === 'POST')
      sent.push([url, JSON.parse(String(options.body))])
    const payload = url === '/api/blueprints' ? [{ name: 'copy', title: 'One into another', yaml }] : url.startsWith('/api/modules') ? [] : { id: 'f' }
    return new Response(JSON.stringify({ payload }), { headers: { 'Content-Type': 'application/json' } })
  }))
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/:rest(.*)*', component: { template: '<i />' } }] })
  const page = mount(BlueprintsPage, { props: { workspace: 'team' }, global: { plugins: [router] } })
  await flushPromises()
  expect(page.text()).not.toContain('Demo')
  /* It stays once the demo is switched off, and its flows don't work any more */
  workspaces.value = [{ id: 'demo', name: 'Demo', isDemo: false } as Workspace]
  await flushPromises()
  expect(page.text()).not.toContain('Demo')
  workspaces.value = [{ id: 'demo', name: 'Demo', isDemo: true } as Workspace]
  await flushPromises()
  expect(page.get('.page-desc a').attributes('href')).toBe('/w/demo/flows')
  await page.get('.blueprint button').trigger('click')
  await flushPromises()
  expect(sent).toEqual([['/api/flows?workspace=team', { title: 'copy', yaml }]])
  expect(router.currentRoute.value.path).toBe('/flows/f')
  page.unmount()
  workspaces.value = []
  vi.unstubAllGlobals()
})
