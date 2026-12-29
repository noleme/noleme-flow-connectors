import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { Me } from '@/domain/person'
import ActivationsPage from '@/pages/activations/ActivationsPage.vue'
import { router } from '@/router'
import { me } from '@/services/tools/me'

const EVERYONE = me.value

beforeEach(() => vi.stubGlobal('fetch', vi.fn(async () => Response.json({ payload: { items: [], total: 0 } }))))
afterEach(() => {
  me.value = EVERYONE
  vi.unstubAllGlobals()
})
enableAutoUnmount(afterEach)

it.each<[string, Partial<Me>, boolean]>([
  ['an admin of the application', { isAdmin: true }, true],
  ['an admin of the workspace', { isAdmin: false, roles: { team: 'ADMIN' } }, false],
  ['an operator', { isAdmin: false, roles: { team: 'OPERATOR' } }, false],
])('offers the run limits only to an admin of the application: %s', async (_, who, isOffered) => {
  me.value = { ...EVERYONE, isLogin: true, ...who }
  const page = mount(ActivationsPage, { props: { workspace: 'team' }, global: { plugins: [router] } })
  await flushPromises()
  expect(page.findAll('button').some(button => button.text() === 'Run limits')).toBe(isOffered)
})
