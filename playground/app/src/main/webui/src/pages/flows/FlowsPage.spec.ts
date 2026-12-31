import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { defineComponent, type Component } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import type { Endpoint } from '@/domain/endpoint'
import type { Schedule } from '@/domain/schedule'
import ActivationsPage from '@/pages/activations/ActivationsPage.vue'
import FlowsPage from '@/pages/flows/FlowsPage.vue'

const schedule = (more: Partial<Schedule>): Schedule => ({ flow: '', when: { kind: 'every', many: 10, unit: 'MINUTES' }, inputs: {}, isOn: true, since: '2027-01-04T10:00:00Z', next: '2027-01-04T10:10:00Z', skipped: 0, ...more })
const endpoint = (isOn: boolean): Endpoint => ({ flow: '', verb: 'POST', result: 'totals', format: 'JSON', asked: [], inputs: {}, cacheSeconds: null, since: '2027-01-04T10:00:00Z', isOn })
const flow = (id: string, schedule: Schedule | null, endpoint: Endpoint | null) => ({ id, name: id, title: id, version: 1, updatedAt: '2027-01-04T10:00:00Z', last: null, schedule, endpoint })
const FLOWS = [flow('on', schedule({}), endpoint(true)), flow('off', schedule({ isOn: false, next: null }), endpoint(false)), flow('none', null, null)]
let asked: string[]

beforeEach(() => {
  vi.useFakeTimers()
  asked = []
  vi.stubGlobal('fetch', vi.fn(async (url: string) => {
    asked.push(url)
    const items = url.startsWith('/api/flows') && !url.includes('name=nope') ? FLOWS : []
    return Response.json({ payload: { items, total: items.length } })
  }))
})
afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
})
enableAutoUnmount(afterEach)

async function open(component: Component, at: string) {
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/:rest(.*)*', component: defineComponent({ template: '<i />' }) }] })
  await router.push(at)
  const page = mount(component, { props: { workspace: 'team' }, global: { plugins: [router] }, attachTo: document.body })
  await flushPromises()
  return { page, router }
}

it('shows what triggers each flow, and leads to its runs', async () => {
  const { page } = await open(FlowsPage, '/w/team/flows')
  const [on, off, none] = page.findAll('tbody tr')
  const triggers = (row: typeof on) => row!.findAll('.table-triggers li').map(one => [one.text(), one.classes('is-on')])
  expect([on, off, none].map(triggers)).toEqual([[['every 10 minutes', true], ['API', true]], [['every 10 minutes, paused', false], ['API, paused', false]], []])
  expect(on!.get('.table-triggers li').attributes('title')).toMatch(/^Scheduled: every 10 minutes\nNext run on /)
  expect(off!.get('.table-triggers li').attributes('title')).toBe('Paused: every 10 minutes')
  expect(on!.findAll('.table-action a').map(link => link.attributes('href'))).toEqual(['/flows/on', '/w/team/runs?flow=on'])
})

it('asks the server for the flows that match, and keeps the filters in the address', async () => {
  const { page, router } = await open(FlowsPage, '/w/team/flows?trigger=API')
  expect(asked.at(-1)).toBe('/api/flows?workspace=team&trigger=API&sort=SAVED&order=DESC&page=1&size=25')
  await page.get('.filters input').setValue(' nope ')
  vi.advanceTimersByTime(300)
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({ trigger: 'API', name: 'nope' })
  expect(asked.at(-1)).toBe('/api/flows?workspace=team&name=nope&trigger=API&sort=SAVED&order=DESC&page=1&size=25')
  expect(page.get('.table-empty').text()).toBe('No flow matches these filters.')
  await page.get('.filters button').trigger('click')
  await flushPromises()
  expect(asked.at(-1)).toBe('/api/flows?workspace=team&sort=SAVED&order=DESC&page=1&size=25')
})

it('filters the runs by flow, state, time and duration', async () => {
  const { page } = await open(ActivationsPage, '/w/team/runs?flow=on')
  const runs = () => asked.filter(url => url.startsWith('/api/activations')).at(-1)
  expect(runs()).toBe('/api/activations?workspace=team&flow=on&sort=STARTED&order=DESC&page=1&size=25')
  const [flows, states, within, lasted] = page.findAll('.filters select')
  expect(flows!.findAll('option').map(option => option.text())).toEqual(['All flows', 'on', 'off', 'none'])
  await states!.setValue('FAILED')
  await flushPromises()
  await within!.setValue('3600')
  await flushPromises()
  await lasted!.setValue('10')
  await flushPromises()
  expect(runs()).toBe('/api/activations?workspace=team&flow=on&state=FAILED&within=3600&lasted=10&sort=STARTED&order=DESC&page=1&size=25')
  expect(page.text()).toContain('No run matches these filters.')
})

it('sorts the flows by a column, the other way around at the second click, and keeps it when the filters go', async () => {
  const { page, router } = await open(FlowsPage, '/w/team/flows?trigger=API')
  const sorted = () => page.findAll('th').filter(head => head.attributes('aria-sort')).map(head => [head.text(), head.attributes('aria-sort')])
  expect(page.findAll('.table-sort').map(button => button.text())).toEqual(['Flow', 'Saved', 'Last run'])
  expect(sorted()).toEqual([['Saved', 'descending']])
  await page.findAll('.table-sort')[2]!.trigger('click')
  await flushPromises()
  expect(asked.at(-1)).toBe('/api/flows?workspace=team&trigger=API&sort=LAST_RUN&order=DESC&page=1&size=25')
  await page.findAll('.table-sort')[2]!.trigger('click')
  await flushPromises()
  expect(sorted()).toEqual([['Last run', 'ascending']])
  await page.get('.filters button').trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({ sort: 'LAST_RUN', order: 'ASC' })
  expect(asked.at(-1)).toBe('/api/flows?workspace=team&sort=LAST_RUN&order=ASC&page=1&size=25')
})

it('sorts the runs by flow, or by when they started', async () => {
  const { page } = await open(ActivationsPage, '/w/team/runs')
  expect(page.findAll('.table-sort').map(button => button.text())).toEqual(['Flow', 'Started'])
  await page.findAll('.table-sort')[0]!.trigger('click')
  await flushPromises()
  expect(asked.filter(url => url.startsWith('/api/activations')).at(-1)).toBe('/api/activations?workspace=team&sort=FLOW&order=ASC&page=1&size=25')
})
