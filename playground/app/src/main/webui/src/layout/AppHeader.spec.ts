import { enableAutoUnmount, mount } from '@vue/test-utils'
import { afterEach, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import AppHeader from '@/layout/AppHeader.vue'
import { routes } from '@/router'
import { me, WHY_NOT_CHAT } from '@/services/tools/me'

const EVERYONE = me.value
afterEach(() => {
  me.value = EVERYONE
  vi.unstubAllGlobals()
})
enableAutoUnmount(afterEach)

it('has the assistant only for those who were given a role', () => {
  vi.stubGlobal('fetch', async () => Response.json({ payload: [] }))
  const assistant = () => mount(AppHeader, { global: { plugins: [createRouter({ history: createMemoryHistory(), routes })] } }).get('[aria-label="Assistant"]').attributes()
  expect(assistant()).toMatchObject({ title: 'Assistant' })
  expect(assistant()).not.toHaveProperty('disabled')

  me.value = { isLogin: true, id: 'dan', name: 'Dan', email: null, isAdmin: false, mayChat: false, roles: { demo: 'OPERATOR' }, home: 'demo', preferences: null }
  expect(assistant()).toMatchObject({ title: WHY_NOT_CHAT, disabled: '' })
})

it('has all but the assistant in its menu, for when the window is too small', async () => {
  vi.stubGlobal('fetch', async () => Response.json({ payload: [] }))
  me.value = { isLogin: true, id: 'ann', name: 'Ann', email: null, isAdmin: true, mayChat: true, roles: {}, home: 'default', preferences: null }
  const router = createRouter({ history: createMemoryHistory(), routes })
  await router.push('/runs')
  const header = mount(AppHeader, { global: { plugins: [router] } })
  const linksOf = (place: string) => header.findAll(`${place} a`).map(link => [link.text(), link.attributes('href'), link.classes('current')])
  expect(linksOf('.header-menu')).toEqual([...linksOf('.header-nav'), ...linksOf('.header-person')])
  expect(linksOf('.header-menu')).toContainEqual(['Runs', '/runs', true])
  expect(header.findAll('.header-menu button').map(button => button.text())).toEqual(['Dark mode', 'Settings'])
})
