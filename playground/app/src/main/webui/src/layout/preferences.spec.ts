import { flushPromises } from '@vue/test-utils'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { effectScope, type EffectScope } from 'vue'
import type { Preferences } from '@/domain/person'
import { followPreferences } from '@/layout/preferences'
import { useTheme } from '@/layout/theme/useTheme'
import { tool } from '@/services/tools/commands'
import { me } from '@/services/tools/me'
import { pageSize } from '@/services/tools/pages'

const EVERYONE = me.value
const { theme, isDark } = useTheme()
let page: EffectScope
let sent: unknown[]

function open(id: string | null, preferences: Preferences | null) {
  me.value = { ...EVERYONE, isLogin: id !== null, id, preferences }
  page.run(followPreferences)
}

beforeEach(() => {
  page = effectScope()
  sent = []
  theme.value = 'iris'
  isDark.value = false
  pageSize.value = 25
  tool.value = 'curl'
  vi.stubGlobal('fetch', vi.fn(async (url: string, { body }: RequestInit) => {
    sent.push([url, JSON.parse(body as string)])
    return new Response(null, { status: 204 })
  }))
})
afterEach(() => {
  page.stop()
  me.value = EVERYONE
  vi.unstubAllGlobals()
})

it('takes what they chose elsewhere, and tells what they choose next', async () => {
  open('ann', { theme: 'fjord', isDark: true, pageSize: 100, tool: 'httpie' })
  await flushPromises()
  expect([theme.value, isDark.value, pageSize.value, tool.value, localStorage.getItem('playground.palette'), sent]).toEqual(['fjord', true, 100, 'httpie', 'fjord', []])
  pageSize.value = 50
  await flushPromises()
  expect(sent).toEqual([['/api/me/preferences', { theme: 'fjord', isDark: true, pageSize: 50, tool: 'httpie' }]])
})

it('keeps what the browser had for someone who chose nothing yet', async () => {
  open('ann', null)
  await flushPromises()
  expect(sent).toEqual([['/api/me/preferences', { theme: 'iris', isDark: false, pageSize: 25, tool: 'curl' }]])
})

it('leaves aside what this page doesn\'t have', async () => {
  open('ann', { theme: 'gone', isDark: true, pageSize: 7, tool: 'gone' })
  expect([theme.value, isDark.value, pageSize.value, tool.value]).toEqual(['iris', true, 25, 'curl'])
})

it('tells nothing without a login', async () => {
  open(null, null)
  isDark.value = true
  await flushPromises()
  expect(sent).toEqual([])
})
