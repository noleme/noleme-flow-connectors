import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { ApiKey } from '@/domain/person'
import KeysPage from '@/pages/access/KeysPage.vue'
import { me } from '@/services/tools/me'

const key = (id: string, expiresAt: string): ApiKey => ({ id, name: `Key ${id}`, owner: 'Dan', role: 'VIEWER', workspace: null, madeAt: '2026-01-01T00:00:00Z', expiresAt, usedAt: null })
const EVERYONE = me.value
let sent: { method: string; url: string; body: unknown }[]

beforeEach(() => {
  sent = []
  vi.stubGlobal('fetch', vi.fn(async (url: string, options: RequestInit) => {
    if (options.method === 'GET')
      return Response.json({ payload: { keys: [key('new', '2999-01-01T00:00:00Z'), key('old', '2020-01-01T00:00:00Z')], longest: 90 } })
    sent.push({ method: options.method!, url, body: options.body && JSON.parse(String(options.body)) })
    return options.method === 'POST' ? Response.json({ payload: { key: key('made', '2999-01-01T00:00:00Z'), text: 'nflow_secret' } }) : new Response(null, { status: 204 })
  }))
})
afterEach(() => {
  me.value = EVERYONE
  vi.unstubAllGlobals()
})
enableAutoUnmount(afterEach)

it('makes a key within what its owner can do, and shows it once', async () => {
  me.value = { isLogin: true, id: 'dan', name: 'Dan', email: null, isAdmin: false, mayChat: true, roles: { team: 'OPERATOR' }, home: 'team', preferences: null }
  const page = mount(KeysPage, { attachTo: document.body })
  await flushPromises()
  const [name, role, , days] = page.findAll('.key-form :is(input, select)')
  expect(role!.findAll('option').map(option => option.text())).toEqual(['Only call APIs', 'Look only', 'Look and run'])
  expect(days!.findAll('option').map(option => option.text())).toEqual(['7 days', '30 days', '90 days'])
  await name!.setValue(' nightly ')
  await role!.setValue('OPERATOR')
  await days!.setValue(90)
  await page.get('form').trigger('submit')
  await flushPromises()
  expect(sent).toEqual([{ method: 'POST', url: '/api/keys', body: { name: 'nightly', role: 'OPERATOR', workspace: null, days: 90 } }])
  const [text, script, tools] = page.findAll('.key-made pre').map(block => block.text())
  expect(text).toBe('nflow_secret')
  expect(script).toMatch(/^curl .*\/api\/workspaces$/)
  expect(tools).toContain('/mcp --header "X-API-Key: nflow_secret"')
})

it('removes one with a second click', async () => {
  const page = mount(KeysPage, { attachTo: document.body })
  await flushPromises()
  expect(page.findAll('.key-over').map(cell => cell.text().startsWith('Expired on'))).toEqual([true])
  const button = page.get('[aria-label="Remove Key old"]')
  await button.trigger('click')
  expect(sent).toEqual([])
  await button.trigger('click')
  await flushPromises()
  expect(sent).toEqual([{ method: 'DELETE', url: '/api/keys/old', body: undefined }])
})
