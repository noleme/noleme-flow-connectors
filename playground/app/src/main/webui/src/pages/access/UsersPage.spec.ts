import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { User } from '@/domain/person'
import UsersPage from '@/pages/access/UsersPage.vue'
import { router } from '@/router'

const user = (id: string, more: Partial<User>): User => ({ id, name: `Person ${id}`, email: null, role: null, given: null, workspaces: {}, firstSeen: '2026-01-01T00:00:00Z', lastSeen: '2026-01-02T00:00:00Z', isYou: false, ...more })
let sent: { method: string; url: string; body: unknown }[]

beforeEach(() => {
  sent = []
  vi.stubGlobal('fetch', vi.fn(async (url: string, options: RequestInit) => {
    if (options.method === 'GET')
      return Response.json({ payload: [
        user('a', { role: 'ADMIN', isYou: true }),
        user('b', { role: 'VIEWER', given: { role: 'OPERATOR', by: 'Person a', at: '2026-01-01T00:00:00Z' }, workspaces: { team: 'ADMIN' } }),
        user('c', {}),
      ] })
    sent.push({ method: options.method!, url, body: options.body && JSON.parse(String(options.body)) })
    return new Response(null, { status: 204 })
  }))
})
afterEach(() => vi.unstubAllGlobals())
enableAutoUnmount(afterEach)

it('gives a role above the one that the provider gives, and takes it back', async () => {
  const page = mount(UsersPage, { attachTo: document.body, global: { plugins: [router] } })
  await flushPromises()
  const [b, c] = page.findAll('select')
  expect(page.findAll('select')).toHaveLength(2)
  expect(b!.findAll('option').map(option => option.text())).toEqual(['None', 'Operator', 'Admin'])
  expect((b!.element as HTMLSelectElement).value).toBe('OPERATOR')
  expect(page.get('.role-list li').text()).toBe('team Admin')

  await b!.setValue('')
  await flushPromises()
  await c!.setValue('VIEWER')
  await flushPromises()
  expect(sent).toEqual([
    { method: 'DELETE', url: '/api/users/b/role', body: undefined },
    { method: 'PUT', url: '/api/users/c/role', body: { role: 'VIEWER' } },
  ])
})
