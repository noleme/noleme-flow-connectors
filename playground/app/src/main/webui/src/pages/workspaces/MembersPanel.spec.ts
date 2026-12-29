import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { Member } from '@/domain/person'
import MembersPanel from '@/pages/workspaces/MembersPanel.vue'
import { me } from '@/services/tools/me'

const person = (id: string, role: Member['role']): Member => ({ id, name: `Person ${id}`, email: `${id}@example.com`, role })
const EVERYONE = me.value
let sent: { method: string; url: string; body: unknown }[]

beforeEach(() => {
  vi.useFakeTimers()
  sent = []
  vi.stubGlobal('fetch', vi.fn(async (url: string, options: RequestInit) => {
    if (options.method !== 'GET') {
      sent.push({ method: options.method!, url, body: options.body && JSON.parse(String(options.body)) })
      return new Response(null, { status: 204 })
    }
    return Response.json({ payload: url.includes('/people?') ? [person('a', 'VIEWER'), person('c', null)] : [person('a', 'VIEWER'), person('b', 'ADMIN')] })
  }))
})
afterEach(() => {
  me.value = EVERYONE
  vi.useRealTimers()
  vi.unstubAllGlobals()
})
enableAutoUnmount(afterEach)

it('lets an admin of the playground choose the members', async () => {
  me.value = { isLogin: true, id: 'ann', name: 'Ann', email: null, isAdmin: true, mayChat: true, roles: {}, home: 'default', preferences: null }
  const panel = mount(MembersPanel, { props: { workspace: 'team' }, attachTo: document.body })
  await flushPromises()
  await panel.get('[aria-label="Role of Person a"]').setValue('ADMIN')
  await flushPromises()
  await panel.findAll('.btn-danger')[1]!.trigger('click')
  await flushPromises()

  await panel.get('input').setValue('person')
  vi.advanceTimersByTime(300)
  await flushPromises()
  expect(panel.findAll('.members-found button').map(button => button.attributes('aria-label')), 'not the members').toEqual(['Add Person c'])
  await panel.get('.members-found button').trigger('click')
  await flushPromises()
  expect(sent).toEqual([
    { method: 'PUT', url: '/api/workspaces/team/members/a', body: { role: 'ADMIN' } },
    { method: 'DELETE', url: '/api/workspaces/team/members/b', body: undefined },
    { method: 'PUT', url: '/api/workspaces/team/members/c', body: { role: 'VIEWER' } },
  ])
})

it('only shows them to an admin of the workspace', async () => {
  me.value = { isLogin: true, id: 'cyd', name: 'Cyd', email: null, isAdmin: false, mayChat: true, roles: { team: 'ADMIN' }, home: 'team', preferences: null }
  const panel = mount(MembersPanel, { props: { workspace: 'team' }, attachTo: document.body })
  await flushPromises()
  expect(panel.findAll('tbody tr').map(row => row.text())).toEqual(['Person aa@example.comViewer', 'Person bb@example.comAdmin'])
  expect(panel.findAll('button, select, input')).toEqual([])
})
