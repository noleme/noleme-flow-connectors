import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import WorkspaceSwitcher from '@/layout/WorkspaceSwitcher.vue'
import { routes } from '@/router'
import { currentWorkspace } from '@/services/tools/workspace'

const WORKSPACES = [{ id: 'default', name: 'Default', flows: 2 }, { id: 'team', name: 'Team', flows: 1 }, { id: 'lab', name: 'Lab', flows: 0 }]

beforeEach(() => vi.stubGlobal('fetch', async () => new Response(JSON.stringify({ payload: WORKSPACES }), { headers: { 'Content-Type': 'application/json' } })))
afterEach(() => vi.unstubAllGlobals())
enableAutoUnmount(afterEach)

/** @param current the workspace that the page at that address is in */
async function open(path: string, current: string) {
  const router = createRouter({ history: createMemoryHistory(), routes })
  await router.push(path)
  currentWorkspace.value = current
  const menu = mount(WorkspaceSwitcher, { global: { plugins: [router] } })
  await flushPromises()
  const item = (name: string) => menu.findAll('.dropdown-item').find(one => one.get('b').text() === name)!
  return { menu, router, item }
}

it.each([
  ['/', 'default', '/w/team'],
  ['/w/lab', 'lab', '/w/team'],
  ['/modules/crawl', 'default', '/w/team/modules/crawl'],
  ['/w/lab/runs', 'lab', '/w/team/runs'],
  ['/workspaces', 'default', '/workspaces'],
])('stays on the page %s in another workspace', async (path, current, there) => {
  const { router, item } = await open(path, current)
  await item('Team').trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.fullPath).toBe(there)
  expect(currentWorkspace.value).toBe('team')
})

it('leaves a flow, which is in one workspace only, and the settings of one for those of the other', async () => {
  expect((await open('/flows/12', 'default')).item('Team').attributes('href')).toBe('/w/team/flows')
  expect((await open('/workspaces/lab', 'lab')).item('Default').attributes('href')).toBe('/workspaces/default')
})

it('leads to the settings of the current workspace, and to all of them', async () => {
  const { item } = await open('/w/lab/flows', 'lab')
  expect(item('Workspace settings').attributes('href')).toBe('/workspaces/lab')
  expect(item('Manage workspaces').attributes('href')).toBe('/workspaces')
})
