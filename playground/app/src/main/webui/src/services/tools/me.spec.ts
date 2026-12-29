import { afterEach, expect, it, vi } from 'vitest'
import type { Me } from '@/domain/person'
import { router } from '@/router'
import { canChange, loadMe, mayChange, mayRun, me } from '@/services/tools/me'
import { currentWorkspace } from '@/services/tools/workspace'

const EVERYONE = me.value
const signIn = async (roles: Me['roles'], home: string | null, isAdmin = false) => {
  vi.stubGlobal('fetch', vi.fn(async () => Response.json({ payload: { isLogin: true, id: 'dan', name: 'Dan', email: null, isAdmin, mayChat: true, roles, home, preferences: null } })))
  await loadMe()
}
afterEach(() => {
  me.value = EVERYONE
  currentWorkspace.value = 'default'
  vi.unstubAllGlobals()
})

it('starts in a workspace that they can open', async () => {
  await signIn({ team: 'VIEWER', sales: 'ADMIN' }, 'sales')
  expect([currentWorkspace.value, mayRun.value, mayChange.value, canChange('team')]).toEqual(['sales', true, true, false])
  await router.push('/runs?state=FAILED')
  expect(router.currentRoute.value.fullPath).toBe('/w/sales/runs?state=FAILED')
  await router.push('/w/team/flows')
  expect([mayRun.value, mayChange.value]).toEqual([false, false])

  await signIn({ default: 'OPERATOR', team: 'ADMIN' }, 'default')
  await router.push('/flows')
  expect([router.currentRoute.value.fullPath, mayRun.value, mayChange.value]).toEqual(['/flows', true, false])
})

it('lets an admin do everything, and someone without a role nothing', async () => {
  await signIn({}, null)
  expect([mayRun.value, mayChange.value]).toEqual([false, false])
  await signIn({}, 'default', true)
  expect([mayRun.value, mayChange.value, canChange('any')]).toEqual([true, true, true])
})

it('takes no one for an admin when the server does not tell who they are', async () => {
  vi.stubGlobal('fetch', vi.fn(async () => Response.json({ status: { message: 'no' } }, { status: 500 })))
  await expect(loadMe()).rejects.toThrow()
  expect([me.value.isAdmin, mayRun.value, mayChange.value]).toEqual([false, false, false])
})
